#!/usr/bin/env python3
import os
import re
import unittest
from pathlib import Path

os.environ.setdefault("LIBGL_ALWAYS_SOFTWARE", "1")
import moderngl
import numpy as np

SHADERS = Path(__file__).resolve().parents[2] / "app/src/main/assets/shaders"


def source(name, strict=1, compute=True, **defines):
    text = (SHADERS / f"{name}.glsl").read_text()
    text = re.sub(r"^#import (\w+)$",
                  lambda m: (SHADERS / f"utils/import_{m[1]}.glsl").read_text(),
                  text, flags=re.M)
    text = re.sub(r"^precision .*?;\s*", "", text, flags=re.M)
    text = text.replace("#define LAYOUT //", "").replace(
        "\nLAYOUT", "\nlayout(local_size_x=8, local_size_y=8, local_size_z=1) in;")
    for key, value in dict(STRICT_SUPPORT=strict, **defines).items():
        text = re.sub(rf"^#define {key}\s+.*$", f"#define {key} {value}", text, flags=re.M)
    return "#version 430\n" + text


def uniform(program, name, value):
    if name in program:
        program[name].value = value


class ProductionNight(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.ctx = moderngl.create_standalone_context(require=430, backend="egl")

    @classmethod
    def tearDownClass(cls):
        cls.ctx.release()

    def setUp(self):
        self.owned = []
        self.rng = np.random.default_rng(42)

    def tearDown(self):
        for obj in reversed(self.owned):
            obj.release()

    def own(self, obj):
        self.owned.append(obj)
        return obj

    def texture(self, data, dtype="f2"):
        data = np.asarray(data, dtype={"f2": np.float16, "f4": np.float32, "f1": np.uint8}[dtype])
        h, w, c = data.shape
        tex = self.own(self.ctx.texture((w, h), c, data.tobytes(), dtype=dtype))
        tex.filter = (moderngl.NEAREST, moderngl.NEAREST)
        tex.repeat_x = tex.repeat_y = False
        return tex

    def compute(self, name, strict=1, **defines):
        return self.own(self.ctx.compute_shader(source(name, strict, **defines)))

    def dispatch(self, program, size):
        program.run((size[0]+7)//8, (size[1]+7)//8, 1)
        self.ctx.memory_barrier()

    def pack(self, raw, cfa):
        raw_tex = self.texture(raw[..., None])
        sy, sx = (1 if cfa == 2 else 0), (1 if cfa == 1 else 0)
        h, w = raw.shape
        packed = self.texture(np.zeros((h//2+sy, w//2+sx, 4)))
        program = self.compute("merge/merge00")
        raw_tex.use(0)
        uniform(program, "inTexture", 0)
        uniform(program, "cfaShift", (sx, sy))
        uniform(program, "exposure", 1.0)
        packed.bind_to_image(0, read=False, write=True)
        self.dispatch(program, packed.size)
        return raw_tex, packed

    def warp(self, cfa=0, dx=0., dy=0., flow=False, strict=1, field=None, raw=None, alter_raw=None):
        if raw is None:
            y, x = np.mgrid[:70, :94]
            raw = .2 + .03*np.sin(x*.31) + .04*np.cos(y*.29)
        raw_tex, base = self.pack(raw, cfa)
        _, alter = self.pack(np.clip(raw*.3+.4, 0, 1) if alter_raw is None else alter_raw, cfa)
        h, w = raw.shape
        pw, ph = base.size
        aw, ah = w//16+1, h//16+1
        if field is None:
            if flow:
                field = np.zeros((5, 7, 4), dtype=np.float32)
                field[..., :2] = (dx, dy)
            else:
                field = np.zeros((ah, aw, 4), dtype=np.float32)
                field[..., 0] = np.floor(dx)/(w//2)
                field[..., 1] = np.floor(dy)/(h//2)
                field[..., 2] = dx-np.floor(dx)
                field[..., 3] = dy-np.floor(dy)
        alignment = self.texture(field)
        output = self.texture(np.full((ph, pw, 4), -.5))
        support = self.texture(np.full((ph, pw, 4), 37, np.uint8), "f1")
        program = self.compute("merge/mergeAlignFlow" if flow else "merge/mergeAlign", strict)
        raw_tex.use(0)
        alignment.use(1)
        for name, value in dict(inTexture=0, alignmentTexture=1, rawHalf=(w//2, h//2),
                                alignmentSize=(aw, ah), shift=(0, 0), exposure=1.,
                                cfaShift=(int(cfa == 1), int(cfa == 2)), noiseS=.001,
                                noiseO=.0001).items():
            uniform(program, name, value)
        base.bind_to_image(2, read=True, write=False)
        output.bind_to_image(3, read=False, write=True)
        alter.bind_to_image(4, read=True, write=False)
        if strict:
            support.bind_to_image(5, read=False, write=True)
        self.dispatch(program, output.size)
        result = np.frombuffer(output.read(), np.float16).reshape(ph, pw, 4)
        valid = np.frombuffer(support.read(), np.uint8).reshape(ph, pw, 4)
        return result, valid, base, output

    def test_exact_signed_fractional_cfa_footprints_and_odd_dispatch(self):
        for flow in (False, True):
            for cfa in range(4):
                for dx, dy in ((0, 0), (3, -2), (-4, 1), (.75, -.75), (-1.25, 2.25), (-.05, .05), (45, -1)):
                    result, support, _, _ = self.warp(cfa, dx, dy, flow,
                        raw=np.full((70,94), .25) if flow else None)
                    ph, pw = support.shape[:2]
                    y, x = np.mgrid[:ph, :pw]
                    ix, iy = int(np.floor(dx + .5)), int(np.floor(dy + .5))
                    sx, sy = int(cfa == 1), int(cfa == 2)
                    valid = ((2*(x+ix)-sx >= 0) & (2*(y+iy)-sy >= 0)
                             & (2*(x+ix)-sx+1 < 94) & (2*(y+iy)-sy+1 < 70))
                    if not flow:
                        valid &= ((2*x-sx >= 0) & (2*y-sy >= 0)
                                  & (2*x-sx+1 < 94) & (2*y-sy+1 < 70))
                    np.testing.assert_array_equal(support[..., 0] > 0, valid)
                    self.assertTrue(np.all(support[..., 1] == 0))
                    self.assertTrue(np.isfinite(result).all())

    def test_injected_known_shift_recovers_real_cfa_samples_without_wrap(self):
        y, x = np.mgrid[:70, :94]
        def scene(xx, yy):
            return (.25 + .04*np.sin(xx*.4) + .05*np.cos(yy*.3)
                    + .03*((xx.astype(int)&1) + 2*(yy.astype(int)&1)))
        raw = scene(x, y)
        for cfa in range(4):
            for dx, dy in ((3,-2), (-4,1), (0,0)):
                alter = scene(x-2*dx, y-2*dy)
                result, support, base, _ = self.warp(cfa, dx, dy, raw=raw, alter_raw=alter)
                expected = np.frombuffer(base.read(), np.float16).reshape(result.shape)
                valid = support[..., 0] > 0
                np.testing.assert_allclose(result[valid], expected[valid], atol=.0005, rtol=0)
                restored = self.fragment("merge/merge2o", result, (94,70),
                    dict(cfaShift=(int(cfa == 1), int(cfa == 2)), inTexture=0))[..., 0]
                valid_sites = valid[(y+int(cfa == 2))//2, (x+int(cfa == 1))//2]
                np.testing.assert_allclose(restored[valid_sites], raw[valid_sites], atol=.0007, rtol=0)

    def test_wrong_vector_falls_back_to_the_unaligned_sample(self):
        raw = np.random.default_rng(1).uniform(.1, .6, (70, 94))
        for strict in (0, 1):
            result, _, base, _ = self.warp(dx=3, dy=2, strict=strict, raw=raw, alter_raw=raw.copy())
            expected = np.frombuffer(base.read(), np.float16).reshape(result.shape)
            np.testing.assert_allclose(result[8:-8, 8:-8], expected[8:-8, 8:-8], atol=.002, rtol=0)

    def test_invalid_nonfinite_and_enormous_fields(self):
        for flow in (False, True):
            for invalid in (np.nan, np.inf, -np.inf, 65000.):
                shape = (5, 7, 4) if flow else (5, 6, 4)
                field = np.zeros(shape, np.float32)
                field[..., 0] = invalid
                result, support, base, _ = self.warp(flow=flow, field=field)
                self.assertTrue(np.any(support[..., 1] > 0))
                self.assertTrue(np.isfinite(result).all())
                np.testing.assert_array_equal(result,
                    np.frombuffer(base.read(), np.float16).reshape(result.shape))

    def test_rotation_local_field_support_uses_every_neighbor(self):
        w, h = 94, 70
        ah, aw = h//16+1, w//16+1
        y, x = np.mgrid[:ah, :aw]
        angle = .18
        u, v = x*8-w/4, y*8-h/4
        dx = (np.cos(angle)-1)*u - np.sin(angle)*v
        dy = np.sin(angle)*u + (np.cos(angle)-1)*v
        field = np.stack((np.floor(dx)/(w//2), np.floor(dy)/(h//2),
                          dx-np.floor(dx), dy-np.floor(dy)), axis=-1).astype(np.float16)
        _, support, _, _ = self.warp(field=field)
        ph, pw = support.shape[:2]
        yy, xx = np.mgrid[:ph, :pw]
        valid = np.ones((ph, pw), bool)
        for i in range(4):
            tx = np.clip((2*xx)//16 + i%2, 0, aw-1)
            ty = np.clip((2*yy)//16 + i//2, 0, ah-1)
            f = field[ty, tx].astype(np.float32)
            ax = np.floor(np.floor(f[..., 0]*(w//2)+.5)+f[..., 2]+.5)
            ay = np.floor(np.floor(f[..., 1]*(h//2)+.5)+f[..., 3]+.5)
            valid &= (xx+ax >= 0) & (yy+ay >= 0) & (xx+ax < pw) & (yy+ay < ph)
        np.testing.assert_array_equal(support[..., 0] > 0, valid)
        self.assertFalse(valid[0, 0] and valid[-1, -1])

    def combine(self, base_data, alter_data, mask=None, exposure=1., strict=1, noise=.00001,
                roi=None, committed=0, candidate=1, evidence=None, return_evidence=False, weight=.5):
        h, w, _ = base_data.shape
        base, diff = self.texture(base_data), self.texture(alter_data)
        out = self.texture(np.zeros_like(base_data))
        support_data = np.zeros((h, w, 4), np.uint8)
        support_data[..., 0] = 255 if mask is None else mask*255
        support = self.texture(support_data, "f1")
        kernels = self.texture(np.full((max(1,h//2), max(1,w//2), 4), (1., 1., 0., 1.)))
        kernels.filter = (moderngl.LINEAR, moderngl.LINEAR)
        counters = np.zeros(3 + h*w, np.uint32)
        if evidence is not None:
            counters[3:] = np.asarray(evidence, np.uint32).reshape(-1)
        stats = self.own(self.ctx.buffer(counters.tobytes()))
        stats.bind_to_storage_buffer(0)
        program = self.compute("merge/mergeCombineWeight1", strict)
        kernels.use(0)
        uniform(program, "kernelsMap", 0)
        for name, value in dict(weight=weight, exposure=exposure, noiseS=0., noiseO=noise,
                                admissionRoi=(0, 0, w, h) if roi is None else roi,
                                committedContributors=committed, candidateContributor=candidate).items():
            uniform(program, name, value)
        base.bind_to_image(0, read=True, write=False)
        diff.bind_to_image(1, read=True, write=False)
        out.bind_to_image(2, read=False, write=True)
        if strict:
            support.bind_to_image(3, read=True, write=False)
        self.dispatch(program, out.size)
        values = np.frombuffer(stats.read(), np.uint32)
        result = (np.frombuffer(out.read(), np.float16).reshape(h, w, 4).astype(np.float32),
                  values[:3])
        return result + (values[3:].reshape(h, w),) if return_evidence else result

    def test_discarded_wide_bars_are_not_retained_contributor_evidence(self):
        for portrait in (False, True):
            with self.subTest(portrait=portrait):
                base = np.full((48, 64, 4), .2, np.float32)
                alter = np.full_like(base, .8)
                alter[:6] = .2006
                alter[42:] = .2006
                if portrait:
                    base, alter = base.transpose(1, 0, 2), alter.transpose(1, 0, 2)
                roi = (6, 0, 42, 64) if portrait else (0, 6, 64, 42)
                ys, xs = slice(roi[1], roi[3]), slice(roi[0], roi[2])
                full, global_stats = self.combine(base, alter)
                retained, roi_stats, evidence = self.combine(base, alter, roi=roi, return_evidence=True)
                self.assertGreater(global_stats[1], 0)
                self.assertEqual(roi_stats[0], 64*36)
                self.assertEqual(roi_stats[1], 0)
                self.assertEqual(roi_stats[2], 0)
                self.assertEqual(int(np.bitwise_or.reduce(evidence[ys, xs], axis=None)), 0)
                np.testing.assert_array_equal(full, retained)
                np.testing.assert_array_equal(full[ys, xs],
                                             base[ys, xs].astype(np.float16).astype(np.float32))
                self.assertGreater(float(abs(full-base).max()), .0001)

    def test_later_intersection_loses_earlier_alters_only_evidence(self):
        base = np.full((48, 64, 4), .2, np.float32)
        alter = np.full_like(base, .8)
        alter[:, :6] = .2006
        first, stats, evidence = self.combine(base, alter, return_evidence=True)
        self.assertGreater(stats[1], 0)
        self.assertEqual(int(np.bitwise_or.reduce(evidence, axis=None)), 1)
        mask = np.ones((48, 64), np.uint8)
        mask[:, :8] = 0
        _, later_stats, later_evidence = self.combine(first, base, mask,
            roi=(8, 2, 64, 44), committed=1, candidate=2, evidence=evidence,
            weight=1/3, return_evidence=True)
        retained_bits = int(np.bitwise_or.reduce(later_evidence[2:44, 8:64], axis=None))
        self.assertGreater(later_stats[1], 0)
        self.assertEqual(retained_bits, 2)
        self.assertEqual(int(np.bitwise_or.reduce(later_evidence[:, :8], axis=None)), 1)
        self.assertNotEqual(retained_bits & 3, 3)

    def test_rejected_candidate_bit_is_replaced_even_outside_support(self):
        base = np.full((48, 64, 4), .2, np.float32)
        _, _, committed = self.combine(base, base, return_evidence=True)
        rejected = np.full_like(base, .8)
        rejected[:6] = .2006
        _, stats, tentative = self.combine(base, rejected, roi=(0, 6, 64, 42),
            committed=1, candidate=2, evidence=committed, return_evidence=True)
        self.assertEqual(stats[1], 0)
        self.assertTrue(np.any(tentative & 2))
        mask = np.ones((48, 64), np.uint8)
        mask[:6] = 0
        _, next_stats, next_evidence = self.combine(base, np.full_like(base, .8), mask,
            committed=1, candidate=2, evidence=tentative, return_evidence=True)
        self.assertEqual(next_stats[1], 0)
        self.assertFalse(np.any(next_evidence & 2))
        np.testing.assert_array_equal(next_evidence, committed)

    def test_all_31_alter_bits_survive_without_sign_or_float_conversion(self):
        base = np.full((9, 13, 4), .2, np.float32)
        evidence = np.full((9, 13), 0x3fffffff, np.uint32)
        _, stats, result = self.combine(base, base, committed=0x3fffffff, candidate=0x40000000,
                                        evidence=evidence, return_evidence=True)
        self.assertEqual(stats[1], 9*13)
        np.testing.assert_array_equal(result, np.full_like(evidence, 0x7fffffff))

    def test_nonfinite_early_return_clears_candidate_but_preserves_committed_bits(self):
        base = np.full((9, 13, 4), .2, np.float32)
        mask = np.ones((9, 13), np.uint8)
        mask[:2] = 0
        out, stats, evidence = self.combine(base, np.full_like(base, np.nan), mask,
            committed=1, candidate=2, evidence=np.full((9, 13), 3, np.uint32),
            return_evidence=True)
        self.assertEqual(stats[1], 0)
        self.assertGreater(stats[2], 0)
        np.testing.assert_array_equal(evidence, np.ones_like(evidence))
        np.testing.assert_array_equal(out, base.astype(np.float16).astype(np.float32))

    def test_moving_object_keeps_reference_without_changing_geometry(self):
        base = np.full((39, 53, 4), .2, np.float32)
        alter = base.copy()
        alter[12:22, 25:35] = .7
        base[12:22, 8:18] = .7
        out, stats = self.combine(base, alter)
        self.assertLess(float(np.max(abs(out[14:20, 10:16]-base[14:20, 10:16]))), .001)
        self.assertLess(float(np.max(abs(out[14:20, 27:33]-.2))), .001)
        self.assertEqual(stats[0], base.shape[0]*base.shape[1])
        self.assertGreater(stats[1], 0)
        self.assertEqual(stats[2], 0)

    def test_noisy_flat_noise_reduction_and_bounded_residual_halos(self):
        shape = (39, 53, 4)
        sigma = .004
        base = self.rng.normal(.2, sigma, shape)
        alter = self.rng.normal(.2, sigma, shape)
        mask = np.ones(shape[:2], np.uint8)
        mask[:, :5] = 0
        out, stats = self.combine(base, alter, mask, noise=sigma*sigma)
        np.testing.assert_array_equal(out[:, :5], base[:, :5].astype(np.float16).astype(np.float32))
        self.assertTrue(np.isfinite(out).all())
        self.assertLess(float(np.var(out[:, 12:])), .8*float(np.var(base[:, 12:])))
        self.assertEqual(stats[0], shape[0]*(shape[1]-5))
        for level in (0., .2, 1.):
            data = np.full(shape, level)
            result, _ = self.combine(data, data)
            np.testing.assert_array_equal(result, data.astype(np.float16).astype(np.float32))

    def test_bracket_clipping_and_wholly_unrelated_rejection(self):
        base = np.full((19, 27, 4), .2)
        clipped = np.full_like(base, .25)
        out, stats = self.combine(base, clipped, exposure=.25)
        np.testing.assert_array_equal(out, base.astype(np.float16).astype(np.float32))
        self.assertEqual(stats[1], 0)
        _, stats = self.combine(base, np.full_like(base, .8))
        self.assertEqual(stats[1], 0)

    def test_disabled_feature_preserves_interior_residual_output(self):
        data = self.rng.normal(.2, .003, (39, 53, 4))
        alternate = self.rng.normal(.2, .003, data.shape)
        strict, _ = self.combine(data, alternate, noise=.000009)
        legacy, _ = self.combine(data, alternate, strict=0, noise=.000009)
        np.testing.assert_array_equal(strict, legacy)

    def fragment(self, name, data, output_size, uniforms, defines=None, gain_map=None):
        program = self.own(self.ctx.program(vertex_shader="""#version 430
        in vec2 position;
        void main() { gl_Position=vec4(position,0,1); }""",
            fragment_shader=source(name, compute=False, **(defines or {}))))
        vertex = self.own(self.ctx.buffer(np.array([[-1,-1],[1,-1],[-1,1],[1,1]], np.float32).tobytes()))
        vao = self.own(self.ctx.simple_vertex_array(program, vertex, "position"))
        raw = self.texture(data, "f4")
        gain = self.texture(np.ones((4, 5, 4)) if gain_map is None else gain_map, "f4")
        gain.filter = (moderngl.LINEAR, moderngl.LINEAR)
        out = self.own(self.ctx.texture(output_size, 4, dtype="f4"))
        fbo = self.own(self.ctx.framebuffer([out]))
        fbo.use()
        self.ctx.viewport = (0, 0, *output_size)
        raw.use(0)
        gain.use(1)
        for name_, value in dict(InputBuffer=0, GainMap=1, Watermark=1, Noise=1, **uniforms).items():
            uniform(program, name_, value)
        vao.render(moderngl.TRIANGLE_STRIP)
        return np.frombuffer(out.read(), np.float32).reshape(output_size[1], output_size[0], 4)

    def test_sdr_gainmap_rotation_and_aspect_same_native_crop(self):
        w, h = 32, 24
        y, x = np.mgrid[:h, :w]
        gray = (x+y*w)/(w*h)*.8
        data = np.repeat(gray[..., None], 4, axis=-1).astype(np.float32)
        data[..., 3] = 1
        for rotation in range(4):
            size = (w, h) if rotation%2 == 0 else (h, w)
            for mirror in (False, True):
                params = dict(nativeCrop=True, rotate=rotation, mirror=mirror, cropSize=(w,h),
                              rawSize=(w,h), uInFull=(w,h), uInOrigin=(0,0),
                              uLinFullSize=size, uLinGridSize=size, sensorGainRegion=(.1,.2,.7,.7))
                sdr = self.fragment("RotateWatermark/addwatermark_rotate", data, size, params, dict(WATERMARK=0))
                gain = self.fragment("ultrahdr/sceneluma", data, size, params)
                np.testing.assert_allclose(sdr[..., 0], gain[..., 0], atol=1e-6)
                self.assertAlmostEqual(float(sdr[..., 0].sum()), float(gray.sum()), places=3)

    def test_nonuniform_shading_keeps_original_sensor_coordinates(self):
        gy, gx, gc = np.mgrid[:4, :5, :4]
        gains = 1 + .2*gx + .3*gy + .05*gc
        data = np.full((48,64,4), .3, np.float32)
        def render(image, left=0, top=0):
            h, w = image.shape[:2]
            params = dict(nativeCrop=True, rotate=0, mirror=False, cropSize=(w,h), rawSize=(w,h),
                          uInFull=(w,h), uInOrigin=(0,0), uLinFullSize=(w,h), uLinGridSize=(w,h),
                          sensorGainRegion=(left/64, top/48, w/64, h/48))
            return self.fragment("ultrahdr/sceneluma", image, (w,h), params, gain_map=gains)[...,0]
        full = render(data)
        for left, top in ((0,0), (12,8)):
            crop = render(data[top:top+36,left:left+48], left, top)
            np.testing.assert_allclose(crop, full[top:top+36,left:left+48], atol=2e-6)

    def test_estimated_gl_matcher_single_level_nonwrapping_known_shift(self):
        from align_bench import make_scene
        w, h, margin = 192, 144, 16
        scene = make_scene(w+2*margin, h+2*margin, 12, .7, True)
        for dx, dy in ((1,-1), (-1,1), (0,0)):
            base = scene[margin:margin+h, margin:margin+w]
            alter = scene[margin-dy:margin-dy+h, margin-dx:margin-dx+w]
            a = self.texture(np.repeat(base[...,None], 4, axis=-1))
            b = self.texture(np.repeat(alter[...,None], 4, axis=-1))
            field = self.texture(np.zeros((h//2,w//2,4)))
            program = self.compute("alignment/align")
            a.use(0)
            b.use(1)
            a.use(2)
            for name, value in dict(baseTexture=0, alterTexture=1, prevAlignment=2,
                                    rawHalf=(w,h), noiseS=1e-6, noiseO=1e-6,
                                    exposure=1., integralNorm=4.47, significancy=2., first=1).items():
                uniform(program, name, value)
            field.bind_to_image(0, read=False, write=True)
            program.run(w//8+1, h//8+1, 1)
            self.ctx.memory_barrier()
            encoded = np.frombuffer(field.read(), np.float16).reshape(h//2,w//2,4).astype(float)
            encoded = encoded[2:h//8-2,2:w//8-2]
            decoded = np.floor(encoded[...,:2]*(w,h)+.5) + encoded[...,2:]
            error = np.linalg.norm(decoded-(dx,dy), axis=-1)
            self.assertLess(float(np.percentile(error,90)), .01)

    def test_all_changed_fragment_shaders_compile(self):
        for name in ("Bayer2Float/tofloat", "Initial/initial", "Initial/modern", "headroom/render",
                     "ltm/exposebayer2", "ltm/exposebayer31", "upscalecrop/anisoupscale"):
            self.fragment(name, np.ones((24,32,4), np.float32)*.2, (32,24), {})


if __name__ == "__main__":
    unittest.main(verbosity=2)
