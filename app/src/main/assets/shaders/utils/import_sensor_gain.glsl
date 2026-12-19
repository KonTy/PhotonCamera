uniform vec4 sensorGainRegion;
vec2 sensorGainCoords(vec2 uv) {
    return sensorGainRegion.z > 0.0 ? sensorGainRegion.xy + uv * sensorGainRegion.zw : uv;
}
