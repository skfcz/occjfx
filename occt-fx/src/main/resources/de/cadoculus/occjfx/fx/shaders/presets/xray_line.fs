// occjfx preset "X-ray": edges and wires as faint lines in the x-ray color (blended like the
// faces). Highlighted edges keep the highlight color.

THE_SHADER_IN vec4 PositionWorld;

const vec3  XRAY_COLOR = vec3(0.55, 0.80, 1.00);
const float OPACITY    = 0.30; //!< 0: no edges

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
  vec4 aColor = vec4(XRAY_COLOR, OPACITY);
  if (occjfxIsHighlighted())
  {
    aColor = vec4(occColor.rgb, 1.0);
  }
  else if (occjfxUseAttributeColor())
  {
    aColor.rgb = occjfxAttributeColor(occjfxCurrentRecord());
  }
  occSetFragColor(occjfxHighlightLine(aColor));
}
