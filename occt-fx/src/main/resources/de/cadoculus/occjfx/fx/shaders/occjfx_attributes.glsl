// occjfx: access to the user attributes of the drawn face / edge.
//
// Put in front of every occjfx shader stage (after the ATTR_* defines generated from the
// AttributeSchema, see OcctShaders). OpenCascade itself adds its declarations (occVertex,
// occMaterial_*, occLight_*, occSampler0, ...) before this file.
//
// - Every vertex carries the global number of its face / edge ("entity", vertex attribute
//   occjfxEntity).
// - The entity table (float texture occSampler1, one texel per entity) holds the record of the
//   entity (x) and its highlight state (y: bit 0 selected, bit 1 hovered).
// - The records are rows of the attribute table (float texture occSampler0): record r has
//   occjfxVec4PerRecord texels, occjfxRecordsPerRow records share one texture row.
// Records, attribute values and states change without rebuilding the geometry.

uniform int occjfxRecordsPerRow;
uniform int occjfxVec4PerRecord;
uniform int occjfxEntitiesPerRow;
uniform sampler2D occSampler1; //!< the entity table (texture unit 1)

#ifdef VERTEX_SHADER
THE_ATTRIBUTE float occjfxEntity;      //!< entity number of the vertex (float, exact up to 2^24)
flat THE_SHADER_OUT int occjfxEntityV; //!< same, passed on to the fragment shader
//! Call in main() of the vertex shader.
void occjfxPassEntity() { occjfxEntityV = int(occjfxEntity + 0.5); }
#define occjfxPassRecord occjfxPassEntity
#else
flat THE_SHADER_IN int occjfxEntityV;
//! Entity (face / edge) number of the current fragment.
int occjfxCurrentEntity() { return occjfxEntityV; }
#endif

//! Entity table entry: x record, y state bits.
vec4 occjfxEntityData(in int theEntity)
{
  int aRow = theEntity / occjfxEntitiesPerRow;
  return texelFetch(occSampler1, ivec2(theEntity - aRow * occjfxEntitiesPerRow, aRow), 0);
}

#ifndef VERTEX_SHADER
//! Record number of the current fragment.
int occjfxCurrentRecord() { return int(occjfxEntityData(occjfxEntityV).x + 0.5); }
//! Highlight state bits of the current fragment (1 selected, 2 hovered); only set with shader
//! highlighting (OcctViewer.setShaderHighlight).
int occjfxCurrentState() { return int(occjfxEntityData(occjfxEntityV).y + 0.5); }
bool occjfxIsSelected() { return (occjfxCurrentState() & 1) != 0; }
bool occjfxIsHovered()  { return (occjfxCurrentState() & 2) != 0; }
//! Edges: bounding a selected (bit 4) / hovered (bit 8) face.
bool occjfxIsBoundarySelected() { return (occjfxCurrentState() & 4) != 0; }
bool occjfxIsBoundaryHovered()  { return (occjfxCurrentState() & 8) != 0; }
#endif

//! The theVec4-th vec4 of a record.
vec4 occjfxAttributeVec4(in int theRecord, in int theVec4)
{
  int aRow = theRecord / occjfxRecordsPerRow;
  int aCol = (theRecord - aRow * occjfxRecordsPerRow) * occjfxVec4PerRecord + theVec4;
  return texelFetch(occSampler0, ivec2(aCol, aRow), 0);
}

//! One attribute value (slot = index of the field in the AttributeSchema).
float occjfxAttribute(in int theRecord, in int theSlot)
{
  vec4 aVec = occjfxAttributeVec4(theRecord, theSlot / 4);
  int  aComp = theSlot - (theSlot / 4) * 4;
  return aComp == 0 ? aVec.x : (aComp == 1 ? aVec.y : (aComp == 2 ? aVec.z : aVec.w));
}

//! True while OpenCascade draws the object highlighted (its own highlighting, i.e. without
//! shader highlighting): occjfx marks normal drawing with alpha 0 in occColor, OpenCascade
//! replaces occColor by the highlight color.
bool occjfxIsHighlighted() { return occColor.a > 0.0; }

// ---- shader highlighting (uniforms set by OcctViewer.setShaderHighlight) ---------------------

uniform vec4  occjfxSelectedColor;        //!< rgb, a = amount blended into the color
uniform float occjfxSelectedTransparency; //!< 0 opaque .. 1 invisible
uniform vec4  occjfxHoveredColor;
uniform float occjfxHoveredTransparency;

#ifndef VERTEX_SHADER
//! Faces: a selected / hovered fragment keeps its color (e.g. the attribute color) and gets a
//! glow in the highlight color, strong at the silhouettes (hover wins); others unchanged. The
//! amount of the highlight style scales the glow, its transparency applies as usual.
vec4 occjfxHighlightGlow(in vec4 theColor, in vec3 theNormal, in vec3 theView)
{
  int   aState = occjfxCurrentState();
  vec4  aStyle;
  float aTransparency;
  if ((aState & 2) != 0)
  {
    aStyle        = occjfxHoveredColor;
    aTransparency = occjfxHoveredTransparency;
  }
  else if ((aState & 1) != 0)
  {
    aStyle        = occjfxSelectedColor;
    aTransparency = occjfxSelectedTransparency;
  }
  else
  {
    return theColor;
  }
  float aRim  = pow(1.0 - abs(dot(normalize(theNormal), normalize(theView))), 2.0);
  vec3  aGlow = aStyle.rgb * aStyle.a * (0.35 + 1.1 * aRim);
  return vec4(min(theColor.rgb + aGlow, vec3(1.0)), theColor.a * (1.0 - aTransparency));
}

//! Edges: a hovered / selected edge, or an edge bounding a hovered / selected face, is drawn
//! in the highlight color (hover wins); others unchanged.
vec4 occjfxHighlightLine(in vec4 theColor)
{
  int aState = occjfxCurrentState();
  if ((aState & (2 | 8)) != 0)
  {
    return vec4(occjfxHoveredColor.rgb, theColor.a);
  }
  if ((aState & (1 | 4)) != 0)
  {
    return vec4(occjfxSelectedColor.rgb, theColor.a);
  }
  return theColor;
}

//! The color of a selected / hovered fragment blended with the highlight color (hover wins);
//! others unchanged. Covers the fragment's own color; occjfxHighlightGlow keeps it visible.
vec4 occjfxHighlight(in vec4 theColor)
{
  int aState = occjfxCurrentState();
  if ((aState & 2) != 0)
  {
    return vec4(mix(theColor.rgb, occjfxHoveredColor.rgb, occjfxHoveredColor.a),
                theColor.a * (1.0 - occjfxHoveredTransparency));
  }
  if ((aState & 1) != 0)
  {
    return vec4(mix(theColor.rgb, occjfxSelectedColor.rgb, occjfxSelectedColor.a),
                theColor.a * (1.0 - occjfxSelectedTransparency));
  }
  return theColor;
}
#endif

// ---- sample color modes (uniforms set from Java, see OcctShaders) ---------------------------

uniform int  occjfxColorMode;      //!< 0: OpenCascade look (object color), 1: color by attribute
uniform int  occjfxColorAttribute; //!< attribute slot used by color mode 1
uniform vec2 occjfxColorRange;     //!< attribute values mapped onto the palette (min, max)

//! Palette blue - cyan - green - yellow - red for t in 0..1.
vec3 occjfxPalette(in float t)
{
  t = clamp(t, 0.0, 1.0);
  return clamp(vec3(1.5 - abs(4.0 * t - 3.0), 1.5 - abs(4.0 * t - 2.0), 1.5 - abs(4.0 * t - 1.0)), 0.0, 1.0);
}

//! Color of a record in color mode 1.
vec3 occjfxAttributeColor(in int theRecord)
{
  float aValue = occjfxAttribute(theRecord, occjfxColorAttribute);
  float aSpan  = max(1.0e-6, occjfxColorRange.y - occjfxColorRange.x);
  return occjfxPalette((aValue - occjfxColorRange.x) / aSpan);
}

//! True if the attribute color replaces the object color for this fragment.
bool occjfxUseAttributeColor() { return occjfxColorMode == 1 && !occjfxIsHighlighted(); }

// ---- Shadertoy style inputs (set by the application, e.g. the ShaderEditor) -----------------

uniform float iTime;       //!< seconds since the inputs were started
uniform vec3  iResolution; //!< viewport size in pixels (width, height, 1)
uniform vec4  iMouse;      //!< xy: mouse position in pixels (origin bottom left), zw: last click
uniform vec4  iMouseWorld; //!< xyz: 3D point under the mouse (world space), w: 1 if valid, else 0

// ---- shadows of the sun light (OcctViewer.setShadowLight) -----------------------------------

uniform int occjfxShadowLight; //!< light index of the shadow casting sun, -1 without shadows

#ifdef THE_NB_SHADOWMAPS
#ifdef VERTEX_SHADER
uniform mat4 occShadowMapMatrices[THE_NB_SHADOWMAPS];
THE_SHADER_OUT vec4 occjfxPosLightSpace;
//! Call in main() of a vertex shader whose fragment shader uses occjfxShadow().
void occjfxPassShadow(in vec4 thePositionWorld) { occjfxPosLightSpace = occShadowMapMatrices[0] * thePositionWorld; }
#else
uniform sampler2D occShadowMapSamplers[THE_NB_SHADOWMAPS];
uniform vec2      occShadowMapSizeBias; //!< x: texel size, y: depth bias
THE_SHADER_IN vec4 occjfxPosLightSpace;
//! Light of the sun reaching the fragment: 1 lit, 0 in shadow (3x3 samples for soft borders);
//! always 1 without shadows.
float occjfxShadow(in vec3 theNormal)
{
  if (occjfxShadowLight < 0)
  {
    return 1.0;
  }
  vec3 aPos = occjfxPosLightSpace.xyz / occjfxPosLightSpace.w;
#ifdef THE_ZERO_TO_ONE_DEPTH
  aPos.xy = aPos.xy * 0.5 + vec2(0.5);
#else
  aPos = aPos * 0.5 + vec3(0.5);
#endif
  if (aPos.x < 0.0 || aPos.x > 1.0 || aPos.y < 0.0 || aPos.y > 1.0 || aPos.z > 1.0)
  {
    return 1.0;
  }
  vec3  aToLight = occLight_Position(occjfxShadowLight);
  float aBias    = max(occShadowMapSizeBias.y * (1.0 - dot(theNormal, aToLight)), occShadowMapSizeBias.y * 0.1);
  float aLit     = 0.0;
  for (int x = -1; x <= 1; ++x)
  {
    for (int y = -1; y <= 1; ++y)
    {
      float aDepth = occTexture2D(occShadowMapSamplers[0], aPos.xy + vec2(x, y) * occShadowMapSizeBias.x).r;
      aLit += (aPos.z - aBias) > aDepth ? 0.0 : 1.0;
    }
  }
  return aLit / 9.0;
}
#endif
#else
#ifdef VERTEX_SHADER
void occjfxPassShadow(in vec4 thePositionWorld) {}
#else
float occjfxShadow(in vec3 theNormal) { return 1.0; }
#endif
#endif
