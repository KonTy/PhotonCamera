in vec2 vPosition;
in vec2 vTexCoord;
out vec2 texCoord;
uniform mat4 uTexRotateMatrix;
uniform mat4 uSurfaceTransform;
uniform int uFlipTexV;
void main() {
    vec2 tc = vTexCoord;
    if (uFlipTexV == 1) tc.y = 1.0 - tc.y;
    texCoord = (uSurfaceTransform * vec4(tc, 0.0, 1.0)).xy;
    gl_Position = uTexRotateMatrix * vec4 ( vPosition.x, vPosition.y, 0.0, 1.0 );
}
