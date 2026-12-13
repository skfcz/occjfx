// occjfx sample: vertex shader of edges and wires (as OpenCascade's unlit line program).

THE_SHADER_OUT vec4 PositionWorld;

void main()
{
  PositionWorld = occModelWorldMatrix * occVertex;
  occjfxPassEntity();
  gl_Position = occProjectionMatrix * occWorldViewMatrix * PositionWorld;
}
