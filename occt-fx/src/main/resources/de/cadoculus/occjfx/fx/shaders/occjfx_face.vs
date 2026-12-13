// occjfx sample: vertex shader of faces. Same as OpenCascade's standard per-pixel (Phong)
// program: position, normal and view direction in world space.

THE_SHADER_OUT vec3 vNormal;       //!< normal in world space
THE_SHADER_OUT vec4 PositionWorld; //!< position in world space
THE_SHADER_OUT vec3 View;          //!< direction to the eye in world space

void main()
{
  PositionWorld = occModelWorldMatrix * occVertex;
  if (occProjectionMatrix[3][3] == 1.0)
  {
    // orthographic: parallel view direction
    View = (occWorldViewMatrixInverse * vec4(0.0, 0.0, 1.0, 0.0)).xyz;
  }
  else
  {
    vec3 anEye = (occWorldViewMatrixInverse * vec4(0.0, 0.0, 0.0, 1.0)).xyz;
    View = normalize(anEye - PositionWorld.xyz);
  }
  vNormal = normalize((occModelWorldMatrixInverseTranspose * vec4(occNormal, 0.0)).xyz);
  occjfxPassEntity();
  gl_Position = occProjectionMatrix * occWorldViewMatrix * PositionWorld;
}
