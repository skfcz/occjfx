# occjfx – OpenCascade for Java (FFM) and JavaFX

This project contains 
* a generator for a C++  to Java FFM binding using an intermediate C layer
* a generated binding of OpenCascade (OCCT 8.x) for Java 22+ using the Foreign Function & Memory API
* an offscreen OCCT renderer that displays models in JavaFX.


The generator uses libclang to parse the OCCT headers and FreeMarker templates to emit C/C++ and Java code. 
The generated C layer is compiled into a shared library (`liboccjfx.so`) that is loaded by the Java runtime. 
The Java layer provides FFM wrappers for OCCT classes, enums, and functions.

```
OCCT headers ──libclang──▶ Java model ──FreeMarker──▶ C API (.h) + C++ shim (.cpp) ──CMake/vcpkg──▶ liboccjfx.so
 (bindings.conf)            (ApiModel/Binding)    └──▶ Java FFM wrappers (.java) ───────Maven─────▶ occt-java.jar
                                                                              occjfx_viewer.cpp ──▶ OcctViewer / OcctView (JavaFX)
```

__This is currently only tested on Linux/X11, but the binding itself is platform neutral (Windows would need `WNT_Window` in the viewer and `.dll` loading, which `Native` already supports).__

## Project Layout

| Path | Content |
|------|---------|
| `generator/` | The toolset: libclang binding (FFM), header parser, data model, binder, FreeMarker templates |
| `generator/src/main/resources/templates/c/` | Templates of the C layer: `types_h`, `runtime_h/cpp`, `package_h` (C header), `package_cpp` (C++ implementation), `umbrella_h`, `sources_cmake` |
| `generator/src/main/resources/templates/java/` | Templates of the Java layer: `class` (FFM wrapper class), `enum`, `library` |
| `bindings.conf` | Which OCCT classes/enums are bound, exclusions, naming |
| `native/` | CMake project (vcpkg manifest mode) building `liboccjfx.so` from the generated sources and the hand written viewer `src/occjfx_viewer.{h,cpp}` |
| `native/generated/` | Generated C/C++ sources and `binding-report.txt` (what was bound, what was skipped and why) |
| `occt-java/` | Java runtime (`de.cadoculus.occjfx.runtime`: library loading, ownership, errors) + generated wrappers (`src/generated/java`, package `de.cadoculus.occjfx.occt.<occt package>`) |
| `occt-fx/` | `OcctViewer` (FFM access to the offscreen renderer), `OcctView` (JavaFX node), demo application |

## Build and run

Requirements: JDK 25 (FFM is final since 22), Maven, CMake ≥ 3.25, Ninja, a C++17 compiler,
libclang (the shared library is enough, no clang headers needed), the vcpkg checkout in `../vcpkg`,
OCCT built with vcpkg in `../occbuild` (as in this folder), and an X11 display (XWayland works).

```bash
./build.sh                       # generator → generate → native (cmake preset "occbuild") → Java, with tests
./run-demo.sh                    # JavaFX demo
./run-demo.sh --snapshot=a.png   # render, save a screenshot of the window, exit
PRESET=vcpkg-occt ./build.sh     # let vcpkg build OCCT from ../OCCT (overlay port), see below
```

Tool locations are set in `env.sh` (`JAVA_HOME`, `VCPKG_ROOT`, `OCCT_BUILD_DIR`, `LIBCLANG_PATH`).
Single steps: `./generate.sh`, `cd native && cmake --preset occbuild && cmake --build --preset occbuild`,
`mvn install`.

### vcpkg

`native/` uses vcpkg in manifest mode, set up like OCCT's own `adm/vcpkg`:

* `vcpkg.json` – dependencies (OpenGL, FreeType, Fontconfig) and the optional feature `occt`,
  which builds OpenCascade itself through vcpkg;
* `vcpkg-configuration.json` – the same registry baseline as OCCT and the overlay ports/triplets of
  `../../OCCT/adm/vcpkg` (the `opencascade` overlay port builds the local OCCT checkout);
* `CMakePresets.json` – `occbuild` (prebuilt OCCT from `$OCCT_BUILD_DIR`, triplet `x64-linux`)
  and `vcpkg-occt` (feature `occt`, triplet `x64-linux-dynamic-release`, OCCT from vcpkg).

## The generator

1. **Parsing** (`parse/HeaderParser`): all headers matching the `class`/`enum` patterns of
   `bindings.conf` are included into one translation unit and parsed with libclang (called via FFM,
   `clang/LibClang`). Function bodies are skipped. Declarations outside the configured source roots
   (std library, system) are ignored. Result: `model/ApiModel` – classes (bases, constructors,
   methods, copyability, abstractness, doc comments), enums, and OCCT 8 namespaces with free
   functions (e.g. `TopoDS::Edge`), which are treated as classes with static methods. Default
   arguments, `occ::handle<T>`, `Standard_Transient` derivation and deprecation are recognized.
2. **Binding** (`emit/Binder`): selects classes (plus their base classes), maps each type
   (primitives, enums, classes by value/reference/pointer, handles, C strings,
   `TCollection_AsciiString`, primitive out-parameters) and decides ownership of results.
   Default arguments produce one C function per arity. Unsupported members (templates such as
   `NCollection_*`, streams, unbound classes, rvalue references, …) are skipped and listed with
   the reason in `native/generated/binding-report.txt`. Java overloads that would clash
   (identical Java signature, incompatible return types with an inherited method) are resolved here.
3. **Emission** (`Generator`): the `Binding` object is handed to the FreeMarker templates.
   Templates can be overridden without rebuilding: `./generate.sh --templates mydir` (files in
   `mydir` take precedence over the built-in ones).

### C layer (generated)

Per OCCT package one C header (`occjfx_gp.h`) and one C++ source (`occjfx_gp.cpp`):

```c
typedef struct occ_gp_Pnt occ_gp_Pnt;                         /* opaque */
occ_gp_Pnt* occ_gp_Pnt__new_2(double theXp, double theYp, double theZp);
double      occ_gp_Pnt__Distance(const occ_gp_Pnt* self, const occ_gp_Pnt* theOther);
void        occ_gp_Pnt__Coord_1(const occ_gp_Pnt* self, double* theXp, double* theYp, double* theZp);
void        occ_gp_Pnt__delete(occ_gp_Pnt* self);
```

* No C++ exception crosses the boundary: errors are stored per thread
  (`occjfx_last_error()`, `occjfx_last_error_type()`), the function returns 0/NULL.
* `Standard_Transient` objects are reference counted: constructors and handle results return one
  reference, `__delete` releases it; `__downcast` performs a `dynamic_cast`.
* `native/tests/c_test.c` is a plain C11 program using the binding.

### Java layer (generated)

```java
TopoDS_Shape box = new BRepPrimAPI_MakeBox(10, 20, 30).shape();
TopoDS_Shape cut = new BRepAlgoAPI_Cut(box, new BRepPrimAPI_MakeCylinder(
        new gp_Ax2(new gp_Pnt(5, 10, -1), gp.dz()), 2, 40).shape()).shape();
for (TopExp_Explorer ex = new TopExp_Explorer(cut, TopAbs_ShapeEnum.TopAbs_EDGE); ex.more(); ex.next()) {
    TopoDS_Edge e = TopoDS.edge(ex.current());
}
double[] x = {0}, y = {0}, z = {0};
new gp_Pnt(1, 2, 3).coord(x, y, z);                           // C++ out parameters
```

* One class per C++ class, same name, package `de.cadoculus.occjfx.occt.<package>`; the C++ inheritance
  (primary base) is mirrored. Methods are lower camel case, OCCT doc comments become Javadoc.
* Each class holds lazily created `MethodHandle`s (downcalls); errors are rethrown as
  `OcctException` (with the OCCT exception type).
* Memory: owned objects are freed by a `Cleaner` or `close()` (`AutoCloseable`); borrowed objects
  (references into another object) keep their owner reachable.
* `OcctLibrary.verify()` checks that native library and Java classes match and that every bound
  class has the address of its Java base class (`occjfx_layout_check`).

## Display in JavaFX

`native/src/occjfx_viewer.cpp` renders with OCCT's own visualization (`V3d_View`,
`AIS_InteractiveContext`, OpenGL) into an offscreen framebuffer:

* a hidden, never mapped X11 window (`Xw_Window`) provides the OpenGL context;
* the view is attached to an `Aspect_NeutralWindow` that shares that native handle but follows the
  size of the JavaFX node; the scene is drawn into a persistent FBO of that size;
* after each frame the FBO is read back as BGRA directly into the `ByteBuffer` of a JavaFX
  `PixelBuffer`, which backs the `WritableImage` shown by `OcctView` (no Java side copies);
* mouse events are forwarded to `AIS_ViewController` (rotate/pan/zoom, dynamic highlighting,
  picking); selected (sub-)shapes are available as `TopoDS_Shape` via `OcctView.getSelection()`;
* frames are rendered on the JavaFX thread, only when something changed, at device resolution on
  HiDPI screens.

This follows the idea of the OCCT/VTK bridge (`IVtk`, OCCT data shown by a foreign rendering
system), but exchanges pixels instead of geometry and keeps the native OCCT renderer, so all AIS
features (selection, highlighting, presentation styles) are available and VTK is not needed (the
OCCT build here has `USE_VTK=OFF`). `OcctViewer` itself is toolkit independent and renders into any
`MemorySegment`.

```java
OcctView view = new OcctView();                 // JavaFX node
view.display(DemoShapes.bottle(50, 70, 30), Color.STEELBLUE);
view.getViewer().setView(OcctViewer.ViewOrientation.ISO);
view.getSelection().addListener(...);           // picked shapes
```

### Using OcctView behind a JavaFX 3D scene

An application can keep its own JavaFX 3D content (axes, labels, gizmos) and let OCCT render the
geometry: put the `OcctView` *behind* a `SubScene` with a transparent fill, make it
mouse transparent, and copy the JavaFX camera to OCCT on every pulse (start that
`AnimationTimer` before the `OcctView`, so it runs first):

```java
view.setAutoFit(false);                         // the camera is set by the application
view.getViewer().setNavigationEnabled(false);   // no OCCT rotate/pan/zoom, picking stays
view.getViewer().setAxesVisible(false);
viewer.setCamera(eye..., center..., up..., fovy, true);  // perspective, vertical FOV in degrees
double[] box = viewer.boundingBox();            // of all displayed shapes, null if empty
```

For the JavaFX `PerspectiveCamera` (vertical field of view, looking along local +Z, +Y pointing
*down* on the screen) the camera transform gives: eye = translation, view direction = column Z,
up = −column Y. Mouse moves and clicks can still be forwarded with `mouseMove`/`mouseButtons` for
highlighting and selection. The OCXViewer reference surface page (branch `occjfx`) is an example.

### User attributes, custom shaders, hover and selection callbacks

Faces and edges can carry user attributes (material quality, assembly level, part number, …)
that are available to GLSL shaders and returned by picking. Demo: the **Attributes** button of
`OcctDemoApp`, implemented in `demo/AttributedBottle.java`.

- **Attribute table.** An `AttributeSchema` names the fields. An `AttributeTable` holds records
  of these fields, and `OcctViewer.setAttributeTable` uploads it as a float texture (4 fields per
  texel, `texelFetch`). Updating values is cheap: upload the table again, and the geometry stays
  as it is.
- **Records.** `displayAttributed(shape, …, record)` displays a shape whose faces and edges all
  refer to `record`. `setSubShapeRecords(id, FACE|EDGE, int[])` gives single faces or edges their
  own record (-1 = the object's record). Faces and edges are numbered 0… in `TopExp::MapShapes`
  order; `subShapeCount` and `subShape(id, type, i)` give their count and the shapes.
  Internally, every vertex carries the global number of its face / edge ("entity"). A second
  texture maps each entity to its record and its highlight state.
- **Changing attributes at run time.** Change values in the `AttributeTable` (`set`, `add`) or
  reassign records (`setSubShapeRecords`, `setRecord`), then call `view.syncAttributes()`. Only
  the textures are uploaded, once in the next frame; the geometry is never rebuilt. The
  **Change attributes** button of the demo does this (`AttributedBottle.changeAttributes`).
- **Shaders.** `setShaders(OcctShaders.sample(schema))` installs the sample programs:
  - Color mode `colorByObject`: the same image as OpenCascade's default Phong shading (checked
    pixel by pixel in `AttributeRenderingTest`).
  - Color mode `colorByAttribute(viewer, schema, "materialQuality", min, max)`: faces and edges
    colored blue → red by the attribute.

  Own programs: `OcctShaders.of(schema, faceVs, faceFs, lineVs, lineFs)`, starting from the
  resources in `de/cadoculus/occjfx/fx/shaders/`. In GLSL, `occjfxAttribute(occjfxCurrentRecord(),
  ATTR_MATERIAL_QUALITY)` reads a field; the `ATTR_*` constants are generated from the schema.
  Uniforms are set with `setShaderUniform`.
- **Highlighting.** By default OpenCascade highlights as usual. `view.setShaderHighlight(selected,
  hovered)` hands it to the shader instead: selected and hovered faces / edges (whole objects in
  selection mode `OBJECT`) are blended with a `HighlightStyle(r, g, b, amount, transparency)`.
  In GLSL use `occjfxIsSelected()`, `occjfxIsHovered()` and `occjfxHighlight(color)`. An object
  is switched to blending only while one of its entities is drawn transparent. Passing
  `(null, null)` restores OpenCascade's highlighting. In the demo, use the "Highlight in shader"
  check box, the colour picker and the amount / transparency sliders.
- **Picking.** `OcctViewer.detected()` and `selected(i)` return a `Pick` with object id,
  face/edge index and record; `AttributeTable.describe(record)` gives the values. `OcctView`
  reports them through callbacks:

```java
view.setOnHover(pick -> label.setText(pick == null ? "-" : pick + " " + table.describe(pick.record())));
view.setOnSelect(picks -> picks.forEach(p -> System.out.println("selected " + p)));
view.getViewer().setSelectionMode(OcctViewer.SelectionMode.FACE);   // or EDGE, OBJECT, ...
```

- **3D point under the mouse.** `OcctView.hoveredPointProperty()` (or `OcctViewer.detectedPoint()`)
  is where the pick ray through the mouse first hits the entity under the mouse, in world
  coordinates. The demo shows it in the status bar.

### Shader editor

`ShaderEditor` (a JavaFX node, "Shader editor" button in the demo) edits the four stage sources
of the custom programs live, in the spirit of Shadertoy:

- **Presets:** "OpenCascade look (default)" (the sample programs), "Toon" (light bands, hard
  highlight, ink silhouettes) and "Neon glow + shadows" (dark bodies lit by a sun with shadows,
  glowing silhouettes, pulsing neon edges, a glow at the 3D point under the mouse) and "X-ray"
  (as in MeshLab: surfaces seen face-on nearly invisible, silhouettes glowing, hidden surfaces
  shining through; needs "Transparent", i.e. `OcctViewer.setShaderBlending(true)`). Open… / Save…
  read and write a set as one `.glsl` file (sections `//// face.vertex`, `//// face.fragment`, …,
  see `ShaderPreset`).
- **Compile errors:** Ctrl+Enter, "Apply" or "Auto apply" (after a typing pause) compile at once
  through `OcctViewer.checkShaders()`. Errors are listed with stage and line (a `#line` directive
  keeps the numbers relative to the edited source); a click selects the line. Programs that do
  not compile are not used: the view keeps the last working ones.
- **Live inputs:** `iTime`, `iResolution`, `iMouse` (pixels, origin bottom left) and `iMouseWorld`
  (xyz of the 3D point under the mouse, w = 1 if valid), declared in `occjfx_attributes.glsl`.
  Switched on automatically for presets that use them; every frame is then redrawn.
- **Shadows:** `OcctViewer.setShadowLight(on, dx, dy, dz)` replaces the default lights by a sun
  casting shadows (plus a dimmed headlight). OpenCascade's own programs draw its shadows on all
  objects; custom programs call `occjfxPassShadow(PositionWorld)` in the vertex stage and
  `occjfxShadow(normal)` in the fragment stage (1 = lit). The demo adds a floor while shadows
  are on.

The programs only apply to objects shown with `displayAttributed`; in the demo, opening the
editor shows the attributed bottle.

## Geometry helpers (`de.cadoculus.occjfx.ext.Geometry`)

Hand written C functions (`native/src/occjfx_geom.cpp`) for things that need OCCT collection
types, which the generator does not bind:

* `bsplineCurve(poles, weights|null, flatKnots, degree)` and
  `bsplineSurface(nu, nv, poles, weights|null, uKnots, vKnots, uDegree, vDegree)` take flat knot
  vectors as in STEP/IGES/OCX (`#poles + degree + 1` values) and derive knots and multiplicities;
* `boundedFace(surface, wire|null, tol)`: face of a surface trimmed by a 3D boundary (2D curves are
  computed with `ShapeFix_Face`, the orientation is corrected so that the boundary encloses the
  face);
* `connectEdges(edges, tol)`: wire from unordered edges with small gaps;
* `sew(shapes, tol)`: `BRepBuilderAPI_Sewing`.

## Extending the binding

Add classes to `bindings.conf` (glob patterns allowed), run `./build.sh`, and check
`native/generated/binding-report.txt` for members that were skipped. Typical next steps:
bind more packages, add type mappings for `NCollection` containers (e.g. as Java lists) or
`Standard_OStream` (e.g. via strings) in `Binder` + templates.

## Limitations

* Linux/X11 for the viewer (the C binding and the Java wrappers are platform neutral; Windows
  would need `WNT_Window` in the viewer and `.dll` loading, which `Native` already supports).
* A viewer must be used from the thread that created it (enforced in `OcctViewer`).
* Template classes (`NCollection_*`, typedefs of them like `TopTools_ListOfShape`), streams,
  nested classes and rvalue references are not bound (listed in the report).
* Java inheritance follows the primary base class only; the layout check reports classes for which
  this assumption does not hold.

## License

This project is licensed under the Apache License - see the [LICENSE](LICENSE) file for details.