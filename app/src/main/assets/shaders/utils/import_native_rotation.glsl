uniform bool nativeCrop;
ivec2 nativeSource(ivec2 p, ivec2 size, int rotation, bool mirrored) {
    ivec2 source = p;
    if (rotation == 1) source = ivec2(size.x - 1 - p.y, p.x);
    if (rotation == 2) source = size - 1 - p;
    if (rotation == 3) source = ivec2(p.y, size.y - 1 - p.x);
    if (mirrored) source.y = size.y - 1 - source.y;
    return source;
}
