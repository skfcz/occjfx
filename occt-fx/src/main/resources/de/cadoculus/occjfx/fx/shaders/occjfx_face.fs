// occjfx sample: fragment shader of faces.
//
// Color mode 0 reproduces OpenCascade's standard per-pixel lighting (Blinn-Phong with the
// lights of the view, the object's material, transparency and clipping planes): the image is
// the same as without a custom shader. Color mode 1 takes the base color from a user attribute.
// Highlighting (hover, selection) keeps working in both modes: OpenCascade's own highlighting
// passes the highlight color as material color; with shader highlighting occjfxHighlightGlow()
// keeps the color and adds a glow in the highlight color (and the transparency).

THE_SHADER_IN vec3 vNormal;
THE_SHADER_IN vec4 PositionWorld;
THE_SHADER_IN vec3 View;

vec3 Diffuse;  //!< diffuse light reaching the fragment
vec3 Specular; //!< specular light reaching the fragment

//! Contribution of one light from direction theLight (normalized, towards the light).
void addLight(in vec3 theLight, in vec3 theNormal, in vec3 theView, in bool theIsFront,
              in int theId, in float theAtten)
{
  vec3  aNormal = theIsFront ? theNormal : -theNormal;
  float aNdotL  = max(0.0, dot(aNormal, theLight));
  float aNdotH  = max(0.0, dot(aNormal, normalize(theLight + theView)));
  float aSpecl  = aNdotL > 0.0 ? pow(aNdotH, occMaterial_Shininess(theIsFront)) : 0.0;
  Diffuse  += occLight_Diffuse(theId)  * aNdotL * theAtten;
  Specular += occLight_Specular(theId) * aSpecl * theAtten;
}

//! Attenuation of point and spot lights (linear / constant, or by range).
float attenuation(in int theId, in float theDist)
{
  float aRange = occLight_Range(theId);
  if (aRange == 0.0)
  {
    return 1.0 / (occLight_ConstAttenuation(theId) + occLight_LinearAttenuation(theId) * theDist);
  }
  if (theDist > aRange)
  {
    return 0.0;
  }
  float aRatio = theDist / aRange;
  aRatio *= aRatio;
  return clamp(1.0 - aRatio * aRatio, 0.0, 1.0) / max(0.0001, theDist * theDist);
}

//! Sums up all light sources of the view (positions and directions are in world space).
void computeLights(in vec3 theNormal, in vec3 theView, in vec3 thePoint, in bool theIsFront)
{
  Diffuse  = vec3(0.0);
  Specular = vec3(0.0);
  for (int anId = 0; anId < occLightSourcesCount; ++anId)
  {
    int aType = occLight_Type(anId);
    if (aType == OccLightType_Direct)
    {
      addLight(occLight_Position(anId), theNormal, theView, theIsFront, anId, 1.0);
      continue;
    }
    vec3  aLight = occLight_Position(anId) - thePoint;
    float aDist  = length(aLight);
    float anAtten = attenuation(anId, aDist);
    if (anAtten <= 0.0)
    {
      continue;
    }
    aLight /= aDist;
    if (aType == OccLightType_Spot)
    {
      float aCosA = dot(occLight_SpotDirection(anId), -aLight);
      if (aCosA >= 1.0 || aCosA < cos(occLight_SpotCutOff(anId)))
      {
        continue;
      }
      if (occLight_SpotExponent(anId) > 0.0)
      {
        anAtten *= pow(aCosA, occLight_SpotExponent(anId) * 128.0);
      }
    }
    addLight(aLight, theNormal, theView, theIsFront, anId, anAtten);
  }
}

void main()
{
  if (occFragEarlyReturn())
  {
    return;
  }
  // clipping planes (as in OpenCascade's standard programs, without plane chains)
  for (int anIndex = 0; anIndex < occClipPlaneCount; ++anIndex)
  {
    vec4 anEquation = occClipPlaneEquations[anIndex];
    if (dot(anEquation.xyz, PositionWorld.xyz / PositionWorld.w) + anEquation.w < 0.0)
    {
      discard;
    }
  }

  bool aFront = gl_FrontFacing;
  vec3 aNormal = normalize(vNormal);
  vec3 aView   = normalize(View);
  computeLights(aNormal, aView, PositionWorld.xyz / PositionWorld.w, aFront);

  // material of the object (or the highlight color while highlighted)
  vec3 anAmbient = occMaterial_Ambient(aFront);
  vec4 aDiffuse  = occMaterial_Diffuse(aFront);
  if (occjfxUseAttributeColor())
  {
    // same ratio of ambient to diffuse as OpenCascade uses for colored materials
    aDiffuse.rgb = occjfxAttributeColor(occjfxCurrentRecord());
    anAmbient    = aDiffuse.rgb * 0.25;
  }
  vec3 aColor = occLightAmbient.rgb * anAmbient
              + Diffuse * aDiffuse.rgb
              + Specular * occMaterial_Specular(aFront)
              + occMaterial_Emission(aFront);
  occSetFragColor(occjfxHighlightGlow(vec4(aColor, aDiffuse.a), aNormal, aView));
}
