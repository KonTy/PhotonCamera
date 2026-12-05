"""Offline host run of the bundled NAFNet ncnn model with the app's tiling.

    python run_host.py model_dir in.jpg out.png [tile=384] [overlap=32] [strength=1.0]

Mirrors AiDenoiseTiler.java (axis starts, linear feather, weight-normalised
accumulation, strength blend) so before/after numbers match the app.
Needs: numpy, pillow, ncnn (pip).
"""
import sys
import time

import ncnn
import numpy as np
from PIL import Image


def starts(n, tile, overlap):
    if n <= tile:
        return [0]
    stride = tile - overlap
    out, s = [], 0
    while True:
        if s + tile >= n:
            out.append(n - tile)
            return out
        out.append(s)
        s += stride


def axis_weights(i, s, tile, prev_end, next_start):
    w = np.ones(tile, np.float32)
    if prev_end is not None:
        o = max(0, prev_end - s)
        k = np.arange(tile)
        w = np.minimum(w, np.minimum(1.0, (k + 1.0) / (o + 1.0)))
    if next_start is not None:
        o = max(0, s + tile - next_start)
        k = np.arange(tile)
        w = np.minimum(w, np.minimum(1.0, (tile - k) / (o + 1.0)))
    return w


def axis_plan(n, tile, overlap):
    st = starts(n, tile, overlap)
    plan = []
    for i, s in enumerate(st):
        pe = st[i - 1] + tile if i > 0 else None
        ns = st[i + 1] if i + 1 < len(st) else None
        plan.append((s, axis_weights(i, s, tile, pe, ns)))
    return plan


def main():
    model_dir, src, dst = sys.argv[1:4]
    tile = int(sys.argv[4]) if len(sys.argv) > 4 else 384
    overlap = int(sys.argv[5]) if len(sys.argv) > 5 else 32
    strength = float(sys.argv[6]) if len(sys.argv) > 6 else 1.0
    img = np.asarray(Image.open(src).convert("RGB"), np.float32) / 255.0
    h, w, _ = img.shape
    net = ncnn.Net()
    net.opt.use_vulkan_compute = False
    net.opt.num_threads = 16
    net.load_param(f"{model_dir}/nafnet_sidd32.ncnn.param")
    net.load_model(f"{model_dir}/nafnet_sidd32.ncnn.bin")
    pad = np.pad(img, ((0, max(0, tile - h)), (0, max(0, tile - w)), (0, 0)), mode="reflect") if (h < tile or w < tile) else img
    acc = np.zeros(pad.shape, np.float32)
    wacc = np.zeros(pad.shape[:2], np.float32)
    ys, xs = axis_plan(pad.shape[0], tile, overlap), axis_plan(pad.shape[1], tile, overlap)
    t0 = time.time()
    n = 0
    for y, wy in ys:
        for x, wx in xs:
            t = np.ascontiguousarray(pad[y:y + tile, x:x + tile].transpose(2, 0, 1))
            ex = net.create_extractor()
            ex.input("in0", ncnn.Mat(t).clone())
            _, o = ex.extract("out0")
            o = np.clip(np.array(o).transpose(1, 2, 0), 0, 1)
            wt = (wy[:, None] * wx[None, :]).astype(np.float32)
            acc[y:y + tile, x:x + tile] += o * wt[..., None]
            wacc[y:y + tile, x:x + tile] += wt
            n += 1
    den = (acc / wacc[..., None])[:h, :w]
    out = img + strength * (den - img)
    print(f"tiles={n} tile={tile} overlap={overlap} ms={(time.time() - t0) * 1000:.0f}")
    Image.fromarray((np.clip(out, 0, 1) * 255 + 0.5).astype(np.uint8)).save(dst)


main()
