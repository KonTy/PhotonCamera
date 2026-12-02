in vec2 vPosition;
in vec2 vTexCoord;
out vec2 texCoord;
uniform mat4 uTexRotateMatrix;
uniform mat4 uSurfaceTransform;
void main() {
    texCoord = (uSurfaceTransform * vec4(vTexCoord, 0.0, 1.0)).xy;
    gl_Position = uTexRotateMatrix * vec4 ( vPosition.x, vPosition.y, 0.0, 1.0 );
}
