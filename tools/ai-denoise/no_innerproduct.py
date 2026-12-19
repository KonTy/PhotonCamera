"""Rewrite ncnn InnerProduct layers as Reshape + 1x1 Convolution (same weights).

Adreno's Vulkan driver cannot compile ncnn's subgroup shader variants (needs SPIR-V 1.3),
and ncnn picks them for InnerProduct/Reduction regardless of Option.use_subgroup_ops.
Convolution has no subgroup variant. Usage: python no_innerproduct.py in.param out.param
"""
import sys

lines = open(sys.argv[1]).read().split("\n")
magic, counts, body = lines[0], lines[1].split(), [l for l in lines[2:] if l.strip()]
out = []
extra_layers = extra_blobs = 0
for l in body:
    t = l.split()
    if t[0] != "InnerProduct":
        out.append(l)
        continue
    name, a, b = t[1], t[4], t[5]
    kv = dict(x.split("=") for x in t[6:])
    n, bias, wsize = kv["0"], kv["1"], kv["2"]
    out.append(f"Reshape                  {name}_r 1 1 {a} {a}_r 0=1 1=1 2={int(wsize) // int(n)}")
    out.append(f"Convolution              {name} 1 1 {a}_r {b} 0={n} 1=1 5={bias} 6={wsize}")
    extra_layers += 1
    extra_blobs += 1
layers, blobs = int(counts[0]) + extra_layers, int(counts[1]) + extra_blobs
open(sys.argv[2], "w").write("\n".join([magic, f"{layers} {blobs}"] + out) + "\n")
