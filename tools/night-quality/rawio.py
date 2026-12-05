#!/usr/bin/env python3
"""Convert image <-> the raw ARGB format used by NightOutputCleanupTest.realSample.
usage: rawio.py to-raw in.jpg out.raw | from-raw in.raw out.png"""
import sys
import numpy as np
from PIL import Image

mode, a, b = sys.argv[1:4]
if mode == "to-raw":
    im = np.asarray(Image.open(a).convert("RGB")).astype(np.uint32)
    h, w = im.shape[:2]
    argb = (0xFF << 24) | (im[..., 0] << 16) | (im[..., 1] << 8) | im[..., 2]
    open(b, "wb").write(np.array([w, h], ">i4").tobytes() + argb.astype(">u4").tobytes())
else:
    d = open(a, "rb").read()
    w, h = np.frombuffer(d[:8], ">i4")
    p = np.frombuffer(d[8:], ">u4").reshape(h, w)
    Image.fromarray(np.stack([(p >> 16) & 255, (p >> 8) & 255, p & 255], -1).astype(np.uint8)).save(b)
