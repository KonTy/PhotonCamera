"""Full-resolution stitch benchmark: wall time + peak RSS, tiled vs single pass.

    python bench.py --mp 12 --frames 5 --tile-rows 1024
Run each config in a fresh subprocess so ru_maxrss is per-config.
"""
import argparse, json, resource, subprocess, sys, time


def run(mp, frames, tile_rows):
    import cv2, numpy as np
    from panorama_core.stitch import StitchConfig, stitch
    h = int((mp * 1e6 / 1.333) ** 0.5); w = int(h * 1.333)
    step = int(w * 0.7)
    rng = np.random.default_rng(3)
    W = step * (frames - 1) + w
    scene = cv2.GaussianBlur(rng.integers(0, 255, (h, W, 3), np.uint8), (0, 0), 3)
    scene = cv2.normalize(scene, None, 40, 215, cv2.NORM_MINMAX)
    for _ in range(int(W * h / 8e3)):
        c = tuple(int(v) for v in rng.integers(0, 255, 3))
        p0 = (int(rng.integers(0, W)), int(rng.integers(0, h)))
        cv2.circle(scene, p0, int(rng.integers(5, 40)), c, -1)
        cv2.rectangle(scene, p0, (p0[0] + int(rng.integers(10, 80)), p0[1] + int(rng.integers(10, 80))), c, 2)
    imgs = [np.ascontiguousarray(scene[:, i * step:i * step + w]) for i in range(frames)]
    del scene
    base = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
    t = time.time()
    out = stitch(imgs, StitchConfig(warp="plane", tile_rows=tile_rows, max_features=int(__import__("os").environ.get("FEATS", 600))))
    dt = time.time() - t
    peak = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
    print(json.dumps(dict(mp=mp, frames=frames, tile_rows=tile_rows, out=list(out.shape[1::-1]),
                          seconds=round(dt, 1), input_rss_mb=base // 1024, peak_rss_mb=peak // 1024)))


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--mp", type=float, default=12)
    ap.add_argument("--frames", type=int, default=5)
    ap.add_argument("--tile-rows", type=int, default=1024)
    ap.add_argument("--child", action="store_true")
    a = ap.parse_args()
    if a.child:
        run(a.mp, a.frames, a.tile_rows)
    else:
        for tr in (0, a.tile_rows):
            subprocess.run([sys.executable, __file__, "--child", "--mp", str(a.mp), "--frames", str(a.frames),
                            "--tile-rows", str(tr)], check=True)
