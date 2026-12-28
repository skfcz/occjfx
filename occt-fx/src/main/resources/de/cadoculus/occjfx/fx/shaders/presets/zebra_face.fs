// occjfx preset "Zebra stripes": reflection lines to judge the quality of a surface.
//
// The surface works as a mirror in a room with parallel black and white stripes. On a smooth
// surface the reflected stripes run smoothly; a dent or bulge bends them, a kink between two
// faces (G0 / G1) breaks them, a jump of curvature (G2) puts a corner into them. The stripes
// move with the camera: rotate the model to scan it. They show the normals of the
// triangulation, so a coarse mesh looks uneven too. Edit the constants, press Ctrl+Enter.

THE_SHADER_IN vec3 vNormal;
THE_SHADER_IN vec4 PositionWorld;
THE_SHADER_IN vec3 View;

uniform vec4 occViewport; //!< x, y, width, height in pixels (set by OpenCascade)

const float STRIPES      = 24.0;                //!< black and white pairs over 180 degrees
const vec3  STRIPE_AXIS  = vec3(0.0, 1.0, 0.0); //!< view space; (0,1,0): horizontal, (1,0,0): vertical
const float FOCAL        = 1.5;                 //!< virtual eye distance; smaller: more stripes on flat faces
const vec3  DARK         = vec3(0.04, 0.04, 0.05);
const vec3  LIGHT        = vec3(0.95, 0.95, 0.95);
const float TINT         = 0.25;                //!< share of the object color in the light stripes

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
  if (!gl_FrontFacing)
  {
    aNormal = -aNormal;
  }

  // Reflection in view space. The eye is a virtual one in perspective, also for the
  // orthographic camera: with parallel view rays a flat face would get a single color.
  vec3 aViewNormal = normalize((occWorldViewMatrix * vec4(aNormal, 0.0)).xyz);
  vec2 aScreen     = (gl_FragCoord.xy - occViewport.xy - 0.5 * occViewport.zw) / occViewport.w;
  vec3 aRay        = reflect(normalize(vec3(aScreen, -FOCAL)), aViewNormal);

  // stripes by the angle to the axis, edges smoothed over one pixel
  float anAngle = acos(clamp(dot(aRay, STRIPE_AXIS), -1.0, 1.0)) / 3.14159265;
  float aWave   = sin(anAngle * STRIPES * 6.2831853);
  float aWidth  = max(fwidth(aWave), 0.0001);
  float aStripe = smoothstep(-aWidth, aWidth, aWave);

  vec3 aBase = occMaterial_Diffuse(gl_FrontFacing).rgb;
  if (occjfxUseAttributeColor())
  {
    aBase = occjfxAttributeColor(occjfxCurrentRecord());
  }
  vec3 aColor = mix(DARK, mix(LIGHT, aBase, TINT), aStripe);
  // highlighted by OpenCascade: its color arrives as material color, keep it visible
  if (occjfxIsHighlighted())
  {
    aColor = mix(aColor, aBase, 0.6);
  }

  vec3 aView = normalize(View);
  occSetFragColor(occjfxHighlightGlow(vec4(aColor, occMaterial_Diffuse(gl_FrontFacing).a), aNormal, aView));
}
