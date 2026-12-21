// occjfx preset "Neon glow + shadows": dark bodies lit by the sun with shadows, glowing
// silhouettes and a glow around the point under the mouse.
//
// Inputs: occjfxShadow(normal) (sun shadow, "Shadows" on), iTime (pulsing colors) and
// iMouseWorld (3D point under the mouse); iTime and iMouse* need "Live inputs" on.
// Edit the constants and press Ctrl+Enter.

THE_SHADER_IN vec3 vNormal;
THE_SHADER_IN vec4 PositionWorld;
THE_SHADER_IN vec3 View;

const vec3  NEON_A      = vec3(0.00, 1.00, 0.95); //!< cyan
const vec3  NEON_B      = vec3(1.00, 0.10, 0.85); //!< magenta
const float BODY        = 0.22;                   //!< brightness of the bodies
const float RIM_POWER   = 3.0;                    //!< sharpness of the silhouette glow
const float RIM_GLOW    = 1.4;                    //!< strength of the silhouette glow
const float MOUSE_RADIUS = 12.0;                  //!< radius of the glow under the mouse (model units)

//! The neon color: cyan to magenta, waving along the height and over time.
vec3 neonColor(in vec3 thePoint)
{
  float t = 0.5 + 0.5 * sin(iTime * 1.5 + thePoint.z * 0.08);
  return mix(NEON_A, NEON_B, t);
}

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

  vec3 aNormal = normalize(vNormal);
  vec3 aView   = normalize(View);
  if (!gl_FrontFacing)
  {
    aNormal = -aNormal;
  }

  vec4 aBase = occMaterial_Diffuse(gl_FrontFacing);
  if (occjfxUseAttributeColor())
  {
    aBase.rgb = occjfxAttributeColor(occjfxCurrentRecord());
  }

  // diffuse + specular of all lights, the sun (occjfxShadowLight) with its shadow
  vec3 aDiffuse  = occLightAmbient.rgb * 0.5;
  vec3 aSpecular = vec3(0.0);
  for (int anId = 0; anId < occLightSourcesCount; ++anId)
  {
    vec3 aLight = occLight_Type(anId) == OccLightType_Direct
                ? occLight_Position(anId)
                : normalize(occLight_Position(anId) - aPoint);
    float aShadow = anId == occjfxShadowLight ? occjfxShadow(aNormal) : 1.0;
    float aNdotL  = max(0.0, dot(aNormal, aLight)) * aShadow;
    aDiffuse  += occLight_Diffuse(anId) * aNdotL;
    aSpecular += occLight_Specular(anId) * pow(max(0.0, dot(aNormal, normalize(aLight + aView))), 80.0) * aShadow;
  }

  // dark, slightly tinted body (full color while OpenCascade highlights it)
  float aBodyLevel = occjfxIsHighlighted() ? 1.0 : BODY;
  vec3  aColor     = aBase.rgb * aBodyLevel * aDiffuse + aSpecular * 0.6;

  // glowing silhouettes: strong where the surface turns away from the eye
  vec3  aNeon = neonColor(aPoint);
  float aRim  = pow(1.0 - abs(dot(aNormal, aView)), RIM_POWER);
  aColor += aNeon * aRim * RIM_GLOW;

  // glow around the 3D point under the mouse
  if (iMouseWorld.w > 0.0)
  {
    float aDist = length(aPoint - iMouseWorld.xyz) / MOUSE_RADIUS;
    aColor += aNeon * exp(-aDist * aDist) * 0.9;
  }

  occSetFragColor(occjfxHighlightGlow(vec4(min(aColor, vec3(1.0)), aBase.a), aNormal, aView));
}
