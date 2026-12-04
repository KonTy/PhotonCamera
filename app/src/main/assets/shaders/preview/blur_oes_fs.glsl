#extension GL_OES_EGL_image_external_essl3 : require
precision mediump float;
uniform samplerExternalOES sTexture;
uniform vec2 uViewSize;
uniform vec2 uFboSize;
// Sharp (viewfinder) rect in surface pixels. The blurred copy places the camera
// image inside it exactly like the sharp pass, so identity when full-surface.
uniform vec2 uSharpOrigin;
uniform vec2 uSharpSize;
// Per-tap maximum offset in VIEW pixels (screen space).
uniform vec2 uOffsetPx;
// Same placement as main_vs.glsl: inverse of its gl_Position matrix, its V flip and
// the SurfaceTexture transform, so the backdrop always matches the sharp pass.
uniform mat4 uInvPosition;
uniform mat4 uSurfaceTransform;
uniform int uFlipTexV;
out vec4 Output;
void main() {
    vec2 scale = uViewSize / uFboSize;
    vec3 sum = vec3(0.0);
    float wsum = 0.0;
    for (int i = -8; i <= 8; i++) {
        // Screen-space tap, converted to the camera texture's sample coordinate.
        vec2 viewPx = gl_FragCoord.xy * scale + uOffsetPx * (float(i) / 8.0);
        vec2 rel = viewPx - uSharpOrigin;
        vec2 ndc = rel / max(uSharpSize, vec2(1.0)) * 2.0 - 1.0;
        vec2 p = (uInvPosition * vec4(ndc, 0.0, 1.0)).xy;
        vec2 tc = vec2((p.x + 1.0) * 0.5, (1.0 - p.y) * 0.5);
        if (uFlipTexV == 1) tc.y = 1.0 - tc.y;
        vec2 uv = (uSurfaceTransform * vec4(tc, 0.0, 1.0)).xy;
        float w = exp(-0.5 * float(i * i) / 18.0);
        sum += texture(sTexture, clamp(uv, vec2(0.0), vec2(1.0))).rgb * w;
        wsum += w;
    }
    Output = vec4(sum / wsum, 1.0);
}
