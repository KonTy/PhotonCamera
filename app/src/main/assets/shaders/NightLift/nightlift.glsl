precision highp float;
precision highp sampler2D;
uniform sampler2D InputBuffer;
uniform float liftGamma;
uniform vec3 blackPoint;
uniform float whiteStretch;
out vec3 Output;
void main() {
    vec3 c = max((texelFetch(InputBuffer, ivec2(gl_FragCoord.xy), 0).rgb - blackPoint) / (vec3(1.0) - blackPoint), vec3(0.0));
    vec3 t = clamp((c - 0.004) / 0.03, 0.0, 1.0);
    t = t * t * (3.0 - 2.0 * t);
    Output = clamp((c + (pow(c, vec3(liftGamma)) - c) * t) * whiteStretch, 0.0, 1.0);
}
