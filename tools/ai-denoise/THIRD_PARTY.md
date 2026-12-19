# AI denoise: third-party model and runtime

Optional Night-mode "AI denoise" (`night_ai_denoise`). No network, no Google Play services / ML Kit.

| Item | Detail |
|---|---|
| Model | NAFNet-SIDD-width32 (real-sensor-noise denoiser, 29.16 M params) |
| Code source | https://github.com/megvii-research/NAFNet (MIT, (c) 2022 megvii-model); paper arXiv:2204.04676 |
| Training data | SIDD, https://abdokamel.github.io/sidd/ - dataset and code released under MIT |
| Original weights | `NAFNet-SIDD-width32.pth`, Google Drive id `1lsByk21Xw-6aW7epCwOQxvm6HYCQZPHZ` (from the NAFNet README); SHA-256 `89c70e808d1783b6c07911306e106aaf0d4f7f3da8c61078b99ff7f8929a26f4` (116,861,841 B) |
| Bundled weights | ncnn fp16 conversion via `convert.py`: `app/src/main/assets/models/nafnet_sidd32.ncnn.bin` SHA-256 `1eba176d9b65f9f80b5c58146c1cb23e3c2d7680b9ecd0c02cd69f5864bc62de` (58,697,428 B); `.param` SHA-256 `1cd55270a22a1e590bf041fb6602effa1ec5ddaaae6390747948d163b6c79b0a` |
| Runtime | ncnn (BSD-3-Clause) with Vulkan, already bundled for FlowNet/KernelNet; see `assets/native_notices/ncnn-LICENSE.txt` |

The conversion rescales LayerNorm by an exact power of two (1/8) so squared deviations stay inside fp16 range, computes channel means with fixed 1x1 convolutions and rewrites InnerProduct as Reshape + 1x1 Convolution (`no_innerproduct.py`), because ncnn's Vulkan Reduction/InnerProduct subgroup shaders fail to compile on Adreno (SPIR-V 1.3). fp32 CPU outputs match the original to ~1e-6.

Reproduce: `python convert.py NAFNet-SIDD-width32.pth OUT_DIR` (needs torch, pnnx). Host check: `run_host.py`, `flat_sigma.py`.
