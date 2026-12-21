// occjfx preset "Toon": cel shading of faces.
//
// A key light from the upper left of the screen (KEY_LIGHT, in view space, so it turns with
// the camera) is reduced to a few flat bands, the specular highlight is a hard spot, and
// fragments seen at a grazing angle become ink: that gives dark silhouettes. With "Shadows"
// on, the sun is the key light and its shadow falls into the darkest band. Color by
// attribute, highlighting and clipping keep working. Edit the constants, press Ctrl+Enter.

THE_SHADER_IN vec3 vNormal;
THE_SHADER_IN vec4 PositionWorld;
THE_SHADER_IN vec3 View;

const vec3  KEY_LIGHT = vec3(-0.6, 0.7, 0.4);       //!< towards the key light, view space
const vec3  BANDS     = vec3(0.45, 0.75, 1.0);      //!< brightness of the dark, middle, lit band
const vec2  STEPS     = vec2(0.15, 0.55);           //!< N.L where the middle / lit band start
const float OUTLINE   = 0.32;                       //!< N.V below which a fragment is ink
const vec3  INK       = vec3(0.07, 0.06, 0.09);     //!< color of silhouettes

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
  if (!gl_FrontFacing)
  {
    aNormal = -aNormal;
  }

  vec4 aBase = occMaterial_Diffuse(gl_FrontFacing);
  if (occjfxUseAttributeColor())
  {
    aBase.rgb = occjfxAttributeColor(occjfxCurrentRecord());
  }

  // key light: the sun with shadows, else a light fixed to the camera
  vec3  aLight  = normalize((occWorldViewMatrixInverse * vec4(normalize(KEY_LIGHT), 0.0)).xyz);
  float aShadow = 1.0;
  if (occjfxShadowLight >= 0)
  {
    aLight  = occLight_Position(occjfxShadowLight);
    aShadow = occjfxShadow(aNormal);
  }
  float aNdotL = max(0.0, dot(aNormal, aLight)) * aShadow;

  // flat bands instead of a smooth gradient
  float aBand  = aNdotL < STEPS.x ? BANDS.x : (aNdotL < STEPS.y ? BANDS.y : BANDS.z);
  vec3  aColor = aBase.rgb * aBand;
  // hard specular spot
  float aSpec = pow(max(0.0, dot(aNormal, normalize(aLight + aView))), 60.0) * aShadow;
  aColor = mix(aColor, vec3(1.0), step(0.5, aSpec) * 0.85);
  // silhouette: surfaces seen almost edge-on become ink (smoothstep against aliasing)
  aColor = mix(INK, aColor, smoothstep(OUTLINE - 0.06, OUTLINE + 0.06, abs(dot(aNormal, aView))));

  occSetFragColor(occjfxHighlightGlow(vec4(aColor, aBase.a), aNormal, aView));
}
