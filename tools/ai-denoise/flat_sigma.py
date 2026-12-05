"""Flat-region noise sigma: std of (image - gaussian(sigma=25)) per channel and in luma/chroma.

    python flat_sigma.py x0 y0 x1 y1 img1 [img2 ...]
"""
import sys

import numpy as np
from PIL import Image
from scipy.ndimage import gaussian_filter

x0, y0, x1, y1 = map(int, sys.argv[1:5])
for p in sys.argv[5:]:
    a = np.asarray(Image.open(p).convert("RGB"), np.float32)[y0:y1, x0:x1]
    r = a - np.stack([gaussian_filter(a[..., c], 25) for c in range(3)], -1)
    y = (0.299 * r[..., 0] + 0.587 * r[..., 1] + 0.114 * r[..., 2])
    print(f"{p}: luma sigma={y.std():.2f}  R/G/B sigma={r[...,0].std():.2f}/{r[...,1].std():.2f}/{r[...,2].std():.2f}  chroma(R-B) sigma={(r[...,0]-r[...,2]).std():.2f}")
