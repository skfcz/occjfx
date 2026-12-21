// occjfx preset "Toon": edges and wires as ink lines. With color by attribute the lines get
// a dark version of the attribute color; highlighted edges keep the highlight color.

THE_SHADER_IN vec4 PositionWorld;

const vec3 INK = vec3(0.06, 0.05, 0.08);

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
  vec3 aColor = INK;
  if (occjfxIsHighlighted())
  {
    aColor = occColor.rgb; // OpenCascade's highlight color
  }
  else if (occjfxUseAttributeColor())
  {
    aColor = occjfxAttributeColor(occjfxCurrentRecord()) * 0.35;
  }
  occSetFragColor(occjfxHighlightLine(vec4(aColor, 1.0)));
}
