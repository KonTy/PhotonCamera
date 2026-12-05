#!/usr/bin/env python3
"""Night output quality: impulses per Mpx, per-channel black p0.5, HF residual std in flat dark areas.
usage: measure.py before.jpg [after.png]   (the flat-area mask comes from the LAST image, so both are compared on the same pixels)"""
import sys
import numpy as np
from PIL import Image
from scipy.ndimage import median_filter, uniform_filter

def load(path):
    a = np.asarray(Image.open(path).convert("RGB")).astype(np.float32)
    return a, 0.299 * a[..., 0] + 0.587 * a[..., 1] + 0.114 * a[..., 2]

def flat_mask(y):
    gy, gx = np.gradient(uniform_filter(y, 15))
    return (y < 110) & (uniform_filter(np.hypot(gx, gy), 31) < 0.15)

paths = sys.argv[1:]
mask = flat_mask(load(paths[-1])[1])
for f in paths:
    a, y = load(f)
    imp = int(((y - median_filter(y, size=5) > 25) & (y < 110)).sum()) / (y.size / 1e6)
    p = [float(np.percentile(a[..., c], 0.5)) for c in range(3)]
    hf = (y - uniform_filter(y, 3))[mask].std() / np.sqrt(1 - 1 / 9)
    print(f"{f}: impulses/Mpx={imp:.0f} blackP0.5 RGB={p[0]:.1f}/{p[1]:.1f}/{p[2]:.1f} flatDarkHFstd={hf:.2f} (flatPx={int(mask.sum())})")
