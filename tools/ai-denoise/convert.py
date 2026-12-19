"""Convert the official NAFNet-SIDD-width32 weights to a fixed-tile ncnn model.

    python convert.py NAFNet-SIDD-width32.pth OUT_DIR [tile=256]

Needs: torch, pnnx (pip). Produces OUT_DIR/nafnet_sidd32.ncnn.{param,bin}
(fp16 weights) which are bundled in app/src/main/assets/models/.
"""
import os
import subprocess
import sys

import torch

from nafnet_arch import NAFNet

pth, out = sys.argv[1], sys.argv[2]
tile = int(sys.argv[3]) if len(sys.argv) > 3 else 256
os.makedirs(out, exist_ok=True)
net = NAFNet()
net.load_state_dict(torch.load(pth, map_location="cpu", weights_only=False)["params"], strict=True)
net.eval()
pt = os.path.join(out, "nafnet_sidd32.pt")
torch.jit.trace(net, torch.zeros(1, 3, tile, tile)).save(pt)
subprocess.check_call(["pnnx", pt, f"inputshape=[1,3,{tile},{tile}]", "fp16=1"], cwd=out)
base = os.path.join(out, "nafnet_sidd32.ncnn.param")
subprocess.check_call([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "no_innerproduct.py"), base, base + ".tmp"])
os.replace(base + ".tmp", base)
