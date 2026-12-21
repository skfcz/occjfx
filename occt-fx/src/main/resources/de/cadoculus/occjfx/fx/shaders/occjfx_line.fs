// occjfx sample: fragment shader of edges and wires.
//
// Color mode 0 draws lines in their aspect color without lighting, like OpenCascade; color
// mode 1 takes the color from a user attribute. While highlighted, occColor is the highlight
// color.

THE_SHADER_IN vec4 PositionWorld;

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
  // occjfx marks normal drawing with alpha 0 in occColor: the line itself is opaque
  vec3 aColor = occColor.rgb;
  if (occjfxUseAttributeColor())
  {
    aColor = occjfxAttributeColor(occjfxCurrentRecord());
  }
  occSetFragColor(occjfxHighlightLine(vec4(aColor, 1.0)));
}
