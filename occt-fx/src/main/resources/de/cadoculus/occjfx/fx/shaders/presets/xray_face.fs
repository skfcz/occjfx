// occjfx preset "X-ray": faces like MeshLab's x-ray shader.
//
// The opacity grows where the surface turns away from the eye: surfaces seen face-on are
// nearly invisible, surfaces seen edge-on glow. MeshLab uses 1 - |N.V|^falloff; here
// (1 - |N.V|)^EDGE_POWER, which keeps inclined surfaces darker (EDGE_POWER 1 is MeshLab's
// look with falloff 1). The objects are drawn blended without depth writes ("Transparent" on), so
// inner and back faces shine through and overlapping layers add up. Color by attribute
// tints the glow, highlighting keeps working. Edit the constants and press Ctrl+Enter.

THE_SHADER_IN vec3 vNormal;
THE_SHADER_IN vec4 PositionWorld;
THE_SHADER_IN vec3 View;

const vec3  XRAY_COLOR   = vec3(0.55, 0.80, 1.00); //!< cold blue white
const float EDGE_POWER   = 2.0;                    //!< higher: only the silhouettes glow
const float INTENSITY    = 0.90;                   //!< opacity at the silhouettes
const float MIN_OPACITY  = 0.03;                   //!< opacity of surfaces seen face-on

void main()
{
  if (occFragEarlyReturn())
  {
    return;
  }
  for (int anIndex = 0; anIndex < occClipPlaneCount; ++anIndex)
  {
    vec4 anEquation = occClipPlaneEquations[anIndex];
    if (dot(anEquation.xyz, PositionWorld.xyz / PositionWorld.w) + anEquation.w < 0.0)
    {
      discard;
    }
  }

  vec3 aNormal = normalize(vNormal);
  vec3 aView   = normalize(View);

  vec3 aColor = XRAY_COLOR;
  if (occjfxIsHighlighted())
  {
    aColor = occMaterial_Diffuse(gl_FrontFacing).rgb; // OpenCascade's highlight color
  }
  else if (occjfxUseAttributeColor())
  {
    aColor = occjfxAttributeColor(occjfxCurrentRecord());
  }

  // both sides alike: the sign of the normal does not matter
  float anEdge  = pow(1.0 - abs(dot(aNormal, aView)), EDGE_POWER);
  float anAlpha = clamp(MIN_OPACITY + anEdge * INTENSITY, 0.0, 1.0);
  occSetFragColor(occjfxHighlightGlow(vec4(aColor * (0.5 + 0.5 * anEdge), anAlpha), aNormal, aView));
}
