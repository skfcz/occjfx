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

__This is currently only tested on Linux/X11. The binding is platform neutral, and the build and packaging are set up for Windows too (`WNT_Window` in the viewer, natives jar `natives-windows-x86_64`), but the Windows build has not been tried yet.__

## Project Layout

| Path | Content |
|------|---------|
| `generator/` | The toolset: libclang binding (FFM), header parser, data model, binder, FreeMarker templates |
| `generator/src/main/resources/templates/c/` | Templates of the C layer: `types_h`, `runtime_h/cpp`, `package_h` (C header), `package_cpp` (C++ implementation), `umbrella_h`, `sources_cmake` |
| `generator/src/main/resources/templates/java/` | Templates of the Java layer: `class` (FFM wrapper class), `enum`, `library` |
| `bindings.conf` | Which OCCT classes/enums are bound, exclusions, naming |
| `native/` | CMake project (vcpkg manifest mode) building `liboccjfx.so` from the generated sources and the hand written viewer `src/occjfx_viewer.{h,cpp}` |
| `native/generated/` | Generated C/C++ sources and `binding-report.txt` (what was bound, what was skipped and why) |
| `native/dist/<platform>/` | Natives staged by the CMake target `occjfx_natives`, the content of the classifier jars (not in git) |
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

## Native libraries and Maven artifacts

`occt-java` is published as one code jar plus one classifier jar per platform with the native
libraries (the binding `occjfx` and all OCCT libraries it needs, ~85 MB unpacked):

| Artifact | Content |
|----------|---------|
| `de.cadoculus.occjfx:occt-java:<version>` | Java runtime + generated wrappers |
| `de.cadoculus.occjfx:occt-java:<version>:natives-linux-x86_64` | `liboccjfx.so`, `libTK*.so.8.0` |
| `de.cadoculus.occjfx:occt-java:<version>:natives-windows-x86_64` | `occjfx.dll`, `TK*.dll` |

Using it:

```xml
<dependency>
  <groupId>de.cadoculus.occjfx</groupId>
  <artifactId>occt-java</artifactId>
  <version>0.1.2</version>
</dependency>
<dependency>
  <groupId>de.cadoculus.occjfx</groupId>
  <artifactId>occt-java</artifactId>
  <version>0.1.2</version>
  <classifier>natives-linux-x86_64</classifier>   <!-- or natives-windows-x86_64, or both -->
  <scope>runtime</scope>
</dependency>
```

The classifier matches the [os-maven-plugin](https://github.com/trustin/os-maven-plugin)
(`<classifier>natives-${os.detected.classifier}</classifier>`). Several natives jars can be on
the class path together: each platform has its own folder. Run with
`--enable-native-access=ALL-UNNAMED` (class path) or `--enable-native-access=occt.java` (module
path; the natives jars have their own automatic module names).

**At run time** (`NativeLoader`) the libraries of the current platform
(`META-INF/native/occjfx/<platform>/` in the jar) are extracted once into a cache directory and
loaded in the order given by the manifest `occjfx-natives.txt`, dependencies first. The cache is
`~/.cache/occjfx/natives/<hash>/<platform>` on Linux (`$XDG_CACHE_HOME`) and
`%LOCALAPPDATA%\occjfx\natives\...` on Windows. The hash is that of the manifest, so different
builds never mix. Extraction is verified (SHA-256) and safe when several JVMs start at the same
time. Later starts only check the file sizes. Properties:

| Property | Meaning |
|----------|---------|
| `occjfx.library.path` (env `OCCJFX_LIBRARY_PATH`) | Load from this directory instead (development: `native/build`) |
| `occjfx.natives.cache` (env `OCCJFX_NATIVES_CACHE`) | Cache directory, e.g. if the home directory is not writable or `noexec` |
| `occjfx.natives.platform` | Platform id instead of the detected one |

`Native.librarySource()` tells which library was loaded. No third-party loader library is used.

Not bundled, expected on the system: libc/libstdc++, OpenGL and X11 (`libGL`, `libX11`) on Linux;
on Windows the system DLLs, and the MSVC runtime (`msvcp140.dll`, `vcruntime140*.dll`), which the
JDK provides in its `bin` directory (bundle it with `-DOCCJFX_BUNDLE_MSVC_RUNTIME=ON`). The
license texts of OCCT and the statically linked libraries (FreeType, zlib) are in the jar under
`licenses/`.

**Building the natives.** The CMake target `occjfx_natives` (`native/cmake/StageNatives.cmake`)
copies `occjfx` and every non-system library it depends on to `native/dist/<platform>`. On Linux
the RUNPATH of each library is set to `$ORIGIN`, which removes the absolute build paths. It also
writes the manifest. `mvn package` in `occt-java` then creates one classifier jar for each
directory present in `native/dist`. Platforms that were not staged are skipped.

```bash
# Linux (part of ./build.sh)
cd native && cmake --build --preset occbuild --target occjfx_natives

# Windows, in an "x64 Native Tools Command Prompt for VS", OCCT_BUILD_DIR = OCCT build tree:
native\build-natives.cmd                       # preset windows-occbuild (or windows-vcpkg-occt)
```

**Release.** Build the natives on each platform, collect them into one checkout
(`native/dist/linux-x86_64` and `native/dist/windows-x86_64`, e.g. as CI artifacts), and deploy
from there:

```bash
mvn -Prelease deploy      # refuses to run unless the natives of both platforms are present
```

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

### Visualization objects from the binding (hybrid API)

The viewer itself (context, view, rendering, picking, attributes, shaders) stays behind the hand
written `occjfx_viewer` API. The OCCT presentation classes are bound as well, so annotations
and styles are created in Java and handed to the viewer:

| Bound | For |
|-------|-----|
| `AIS_TextLabel`, `AIS_Point`, `AIS_Line`, `AIS_Axis`, `AIS_Plane`, `AIS_Trihedron`, `AIS_Shape`, `AIS_ColoredShape` | annotations, helpers, per sub-shape colors |
| `PrsDim_LengthDimension`, `PrsDim_AngleDimension`, `PrsDim_RadiusDimension`, `PrsDim_DiameterDimension` | dimensions with arrows and values |
| `Prs3d_Drawer`, `Prs3d_LineAspect`, `Prs3d_TextAspect`, `Prs3d_PointAspect`, `Prs3d_ArrowAspect`, `Prs3d_ShadingAspect`, `Prs3d_DimensionAspect`, `Prs3d_DatumAspect` | colors, line types and widths, fonts |
| `Prs3d_IsoAspect` | isolines in wireframe (e.g. none: `setUIsoAspect(new Prs3d_IsoAspect(..., 0))`) |
| `BRepOffsetAPI_MakePipeShell` and the enums it uses | sweeps with orientation control (auxiliary spine, binormal, ...) |
| `gp_Elips`, `Geom_Ellipse`, `GC_MakeEllipse`, `GC_MakeArcOfEllipse` | ellipses and elliptic arcs |
| `Graphic3d_MaterialAspect` | materials (e.g. no specular reflection: `AIS_Shape.setMaterial`) |
| `Geom_CartesianPoint`, `Geom_Axis1Placement`, `Geom_Axis2Placement` and the enums they use | arguments of the above |

```java
PrsDim_LengthDimension dim = new PrsDim_LengthDimension(new gp_Pnt(0, 0, 0), new gp_Pnt(50, 0, 0),
        new gp_Pln(new gp_Pnt(0, 0, 0), gp.dz()));
dim.setFlyout(10);
int dimId = view.display(dim, true);                  // selectable: highlighted and picked as a whole

AIS_TextLabel label = new AIS_TextLabel();
label.setText("Länge");                               // TCollection_ExtendedString <-> Java String (UTF-8)
label.setPosition(new gp_Pnt(25, -10, 0));
int labelId = view.display(label, false);

// the AIS_Shape behind a shape shown with view.display(shape, color): line width, dashes, ...
AIS_Shape shape = AIS_Shape.downcast(view.object(shapeId));
shape.setWidth(3);
shape.attributes().setWireAspect(new Prs3d_LineAspect(color, Aspect_TypeOfLine.Aspect_TOL_DASH, 3));
view.redisplay(shapeId);                              // after every change of a displayed object
```

* `display(AIS_InteractiveObject, selectable)` returns an id like `display(shape, color)`;
  `remove(id)`, `clear()`, `redisplay(id)` and `object(id)` work for all ids. The viewer keeps
  its own reference, the Java object may be dropped.
* Change displayed objects only on the viewer (JavaFX) thread, then call `redisplay(id)`.
* Call `attach(object)` before styling an object that is not displayed yet. Some OCCT setters
  (`AIS_Plane.setSize`, `AIS_Trihedron.setSize`, ...) read the viewer's default aspects and
  crash the process on an object that has neither been displayed nor attached.
* Demo: `AxesLauncher` (tool bars for axis line type and width, plane, trihedron, length and angle
  dimensions with flyout, arrows, text position and height, 2D/3D text, units; numbered planes
  across the X axis with their own material and hover highlight, reported to Java through
  `OcctView.setOnHover` / `hoveredPointProperty`).
* Demo: `GeometryLauncher` — curves (line, 60° arc, ellipse, NURBS, a closed wire combining
  them), surfaces (plane, part of a sphere, cylinder, NURBS) and extrusions of a closed or an
  L-shaped section (straight `BRepPrimAPI_MakePrism`, along a NURBS curve `BRepOffsetAPI_MakePipe`,
  twisted by 10° through orientation vectors `BRepOffsetAPI_MakePipeShell` with an auxiliary
  spine) and boolean cuts on a surface (hole inside, notch at the border, no overlap logged as a
  warning; `BRepAlgoAPI_Cut` / `BRepAlgoAPI_Section`, base and hole contours drawn thick) built
  from Java in `CurveExamples` / `SurfaceExamples` / `ExtrusionExamples` / `BooleanExamples`; the driving points (`AIS_Point`, `AIS_TextLabel`) and
  construction lines can be switched on and off and are drawn in the topmost Z layer.
* Selectable objects are picked as a whole (picks report their id). For sub-shape picking,
  attributes and shader highlighting, show shapes with `display(shape, color)` /
  `displayAttributed(...)` and restyle them through `object(id)`.
* `displayText(...)` remains as a shortcut for a camera facing label.
* C: `occjfx_viewer_display_object`, `occjfx_viewer_attach`, `occjfx_viewer_redisplay`,
  `occjfx_viewer_object`.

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
  selection mode `OBJECT`) keep their color (e.g. the attribute color) and get a glow in the
  color of a `HighlightStyle(r, g, b, amount, transparency)`, strongest at the silhouettes; the
  edges of hovered / selected faces are drawn in the highlight color. In GLSL use
  `occjfxHighlightGlow(color, normal, view)` for faces and `occjfxHighlightLine(color)` for edges
  (or `occjfxIsSelected()`, `occjfxIsHovered()`, `occjfxIsBoundarySelected()`,
  `occjfxIsBoundaryHovered()`); `occjfxHighlight(color)` blends the highlight color over the
  color instead. An object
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
- **Color legend.** `ColorLegend` lists attribute value / color pairs of `colorByAttribute` (a
  color bar for more than 12 distinct values). Put it over the `OcctView` in a `StackPane`; it
  lets the mouse through. The demo's "Legend" button shows it at the top right of the 3D view.

### Shader editor

`ShaderEditor` (a JavaFX node, "Shader editor" button in the demo) edits the four stage sources
of the custom programs live, in the spirit of Shadertoy:

- **Presets:** "OpenCascade look (default)" (the sample programs), "Toon" (light bands, hard
  highlight, ink silhouettes) and "Neon glow + shadows" (dark bodies lit by a sun with shadows,
  glowing silhouettes, pulsing neon edges, a glow at the 3D point under the mouse), "X-ray"
  (as in MeshLab: surfaces seen face-on nearly invisible, silhouettes glowing, hidden surfaces
  shining through; needs "Transparent", i.e. `OcctViewer.setShaderBlending(true)`) and "Zebra
  stripes" (reflection lines: dents and bulges bend the stripes, kinks break them). Open… / Save…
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

## Intersections and distances (`de.cadoculus.occjfx.ext.GeometryAnalysis`)

Hand written C functions (`native/src/occjfx_analysis.cpp`):

* `intersect(curve, curve)` / `intersect(edge, edge, tol)`: intersection points and common
  segments with their curve parameters;
* `intersect(curve, surface)` / `intersect(edge, face, tol)`: points, and segments of the curve
  lying in the face;
* `distance(curve, curve)` / `distance(curve, surface)` (also for edges and faces): minimal
  distance with the closest points and parameters.

* `projectOnCurve(point, curves)` / `projectOnSurface(point, faces)`: closest point, with the edge
  or face holding it and whether it is on the border (sew patches first);
* `maxDeviationFromCurves(curves, curves)` / `maxDeviationFromSurface(curves, faces)`: the largest
  distance of a curve, wire or compound of edges from the target. Sampled (32 per smooth piece by
  default, local maxima refined), so very narrow spikes can be missed.

```java
boolean onSurface = GeometryAnalysis.maxDeviationFromSurface(wire, shell).distance() <= tolerance;
var hits = GeometryAnalysis.intersect(edge1, edge2, 1e-3);
double d = GeometryAnalysis.distance(edge, face).distance();
```

Curves and surfaces must be bounded (trim lines, planes, cylinders, ...). The tolerance of
`intersect(edge, face, tol)` finds contacts, it does not tell whether a curve stays within `tol` of
a surface: use
`maxDeviationFromSurface`.

## Extending the binding

Add classes to `bindings.conf` (glob patterns allowed), run `./build.sh`, and check
`native/generated/binding-report.txt` for members that were skipped. Typical next steps:
bind more packages, add type mappings for `NCollection` containers (e.g. as Java lists) or
`Standard_OStream` (e.g. via strings) in `Binder` + templates.

## Limitations

* Tested on Linux/X11 only. The Windows build (presets `windows-*`, `WNT_Window` in the viewer,
  natives packaging) is prepared but has not been tried yet.
* A viewer must be used from the thread that created it (enforced in `OcctViewer`).
* Template classes (`NCollection_*`, typedefs of them like `TopTools_ListOfShape`), streams,
  nested classes and rvalue references are not bound (listed in the report).
* Java inheritance follows the primary base class only; the layout check reports classes for which
  this assumption does not hold.

## License

This project is licensed under the Apache License - see the [LICENSE](LICENSE) file for details.