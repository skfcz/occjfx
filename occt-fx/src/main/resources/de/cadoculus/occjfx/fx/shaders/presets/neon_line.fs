// occjfx preset "Neon glow + shadows": edges and wires as pulsing neon tubes in the color of
// the faces' glow. Highlighted edges keep the highlight color.

THE_SHADER_IN vec4 PositionWorld;

const vec3 NEON_A = vec3(0.00, 1.00, 0.95);
const vec3 NEON_B = vec3(1.00, 0.10, 0.85);

void main()
{
  if (occFragEarlyReturn())
  {
    return;
  }
  vec3 aPoint = PositionWorld.xyz / PositionWorld.w;
  for (int anIndex = 0; anIndex < occClipPlaneCount; ++anIndex)
  {
    vec4 anEquation = occClipPlaneEquations[anIndex];
    if (dot(anEquation.xyz, aPoint) + anEquation.w < 0.0)
    {
      discard;
    }
  }
  float t      = 0.5 + 0.5 * sin(iTime * 1.5 + aPoint.z * 0.08);
  vec3  aColor = mix(NEON_A, NEON_B, t) * (0.8 + 0.2 * sin(iTime * 6.0));
  if (occjfxIsHighlighted())
  {
    aColor = occColor.rgb;
  }
  else if (occjfxUseAttributeColor())
  {
    aColor = occjfxAttributeColor(occjfxCurrentRecord());
  }
  occSetFragColor(occjfxHighlightLine(vec4(aColor, 1.0)));
}
