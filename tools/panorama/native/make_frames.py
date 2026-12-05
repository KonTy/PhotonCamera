"""Renders overlapping pinhole views (4096x3072, rotated by yaw) from one photo treated
as an equirectangular strip, mimicking a phone panning sweep. usage: make_frames.py photo outdir [step_deg] [n]"""
import sys, cv2, numpy as np
src = cv2.imread(sys.argv[1]); out = sys.argv[2]
step = float(sys.argv[3]) if len(sys.argv) > 3 else 30.0
n = int(sys.argv[4]) if len(sys.argv) > 4 else 4
W, H, FOV = 4096, 3072, 66.0
f = (W / 2) / np.tan(np.radians(FOV / 2))
sh, sw = src.shape[:2]
span = 130.0  # degrees of azimuth covered by the photo
xs, ys = np.meshgrid(np.arange(W) - W / 2, np.arange(H) - H / 2)
for i in range(n):
    yaw = np.radians(-span / 2 + 20 + i * step)
    d = np.stack([xs, ys, np.full_like(xs, f)], -1)
    c, s = np.cos(yaw), np.sin(yaw)
    x = d[..., 0] * c + d[..., 2] * s
    z = -d[..., 0] * s + d[..., 2] * c
    az = np.degrees(np.arctan2(x, z)); el = np.degrees(np.arctan2(d[..., 1], np.hypot(x, z)))
    mx = ((az + span / 2) / span * sw).astype(np.float32)
    my = (el / 65.0 * sh + sh / 2).astype(np.float32)
    cv2.imwrite(f"{out}/f{i}.jpg", cv2.remap(src, mx, my, cv2.INTER_LINEAR, borderMode=cv2.BORDER_REFLECT), [cv2.IMWRITE_JPEG_QUALITY, 92])
