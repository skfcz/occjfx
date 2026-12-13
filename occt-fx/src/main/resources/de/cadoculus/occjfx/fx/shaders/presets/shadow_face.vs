// occjfx preset: vertex shader of faces for the Toon and Neon presets. The default face
// vertex shader plus the position in the shadow map of the sun (occjfxPassShadow), which
// the fragment shader reads with occjfxShadow(normal).

THE_SHADER_OUT vec3 vNormal;       //!< normal in world space
THE_SHADER_OUT vec4 PositionWorld; //!< position in world space
THE_SHADER_OUT vec3 View;          //!< direction to the eye in world space

void main()
{
  PositionWorld = occModelWorldMatrix * occVertex;
  if (occProjectionMatrix[3][3] == 1.0)
  {
    View = (occWorldViewMatrixInverse * vec4(0.0, 0.0, 1.0, 0.0)).xyz; // orthographic
  }
  else
  {
    vec3 anEye = (occWorldViewMatrixInverse * vec4(0.0, 0.0, 0.0, 1.0)).xyz;
    View = normalize(anEye - PositionWorld.xyz);
  }
  vNormal = normalize((occModelWorldMatrixInverseTranspose * vec4(occNormal, 0.0)).xyz);
  occjfxPassEntity();
  occjfxPassShadow(PositionWorld);
  gl_Position = occProjectionMatrix * occWorldViewMatrix * PositionWorld;
}
