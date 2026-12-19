#!/usr/bin/env python3
import math
import os
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent


def read_tags(path):
    data = path.read_bytes()
    assert data[:4] == b"II*\x00"
    offset = struct.unpack_from("<I", data, 4)[0]
    count = struct.unpack_from("<H", data, offset)[0]
    tags = {}
    sizes = {1: 1, 2: 1, 3: 2, 4: 4, 5: 8, 7: 1, 10: 8, 11: 4, 12: 8}
    for i in range(count):
        pos = offset + 2 + i*12
        tag, kind, n = struct.unpack_from("<HHI", data, pos)
        length = n*sizes[kind]
        start = pos+8 if length <= 4 else struct.unpack_from("<I", data, pos+8)[0]
        assert start+length <= len(data)
        tags[tag] = (kind, n, data[start:start+length])
    return tags


def gain_maps(opcodes):
    assert struct.unpack_from(">I", opcodes)[0] == 4
    result = []
    pos = 4
    for _ in range(4):
        opcode, version, flags, size = struct.unpack_from(">I4sII", opcodes, pos)
        assert (opcode, version, flags) == (9, b"\x01\x03\x00\x00", 1)
        pos += 16
        fields = struct.unpack_from(">10I", opcodes, pos)
        nodes = struct.unpack_from(">4d", opcodes, pos+40)
        assert all(math.isfinite(value) for value in nodes)
        assert nodes[0] > 0 and nodes[1] > 0
        assert struct.unpack_from(">I", opcodes, pos+72)[0] == 1
        n = fields[8]*fields[9]
        gains = struct.unpack_from(">" + "f"*n, opcodes, pos+76)
        assert size == 76+n*4
        result.append((fields, nodes, gains))
        pos += size
    assert pos == len(opcodes)
    return result


def sample_opcode(opcode, x, y):
    fields, nodes, gains = opcode
    rows, cols = fields[8:]
    spacing_y, spacing_x, origin_y, origin_x = nodes
    gx = min(max((x-origin_x)/spacing_x, 0), cols-1)
    gy = min(max((y-origin_y)/spacing_y, 0), rows-1)
    ix, iy = math.floor(gx), math.floor(gy)
    jx, jy = min(ix+1, cols-1), min(iy+1, rows-1)
    fx, fy = gx-ix, gy-iy
    upper = gains[iy*cols+ix]*(1-fx) + gains[iy*cols+jx]*fx
    lower = gains[jy*cols+ix]*(1-fx) + gains[jy*cols+jx]*fx
    return upper*(1-fy) + lower*fy


def check_dng(path, cfa, origin):
    tags = read_tags(path)
    data = path.read_bytes()
    def values(tag):
        kind, n, payload = tags[tag]
        return struct.unpack("<" + {1: "B", 3: "H", 4: "I"}[kind]*n, payload)

    width = 64 if origin == 0 else 48
    assert values(256) == (width,) and values(257) == (36,)
    assert values(258) == (16,) and values(259) == (1,)
    assert values(33421) == (2, 2)
    assert values(33422) == ((0,1,1,2), (1,0,2,1), (1,2,0,1), (2,1,1,0))[cfa]
    assert values(50829) == (0, 0, 36, width)
    assert 50719 not in tags and 50720 not in tags
    strips, lengths = values(273), values(279)
    image = b"".join(data[start:start+length] for start, length in zip(strips, lengths))
    samples = struct.unpack("<" + "H"*(width*36), image)
    for y in range(36):
        for x in range(width):
            expected = 100 + x+origin + 5*(y+origin)
            assert abs(samples[y*width+x]-expected) <= 1
    phase_row = ((0,0,1,1), (0,0,1,1), (1,0,1,0), (1,0,1,0))[cfa]
    phase_col = ((0,1,0,1), (1,0,1,0), (0,0,1,1), (1,1,0,0))[cfa]
    for channel, (fields, nodes, gains) in enumerate(gain_maps(tags[51009][2])):
        assert fields == (phase_row[channel], phase_col[channel], 36, width, 0, 1, 2, 2, 4, 5)
        spacing_y, spacing_x, origin_y, origin_x = nodes
        assert math.isclose(spacing_y, 1/(3*(36/48)), abs_tol=1e-8)
        assert math.isclose(spacing_x, 1/(4*(width/64)), abs_tol=1e-8)
        assert math.isclose(origin_y, -(origin/48)/(36/48), abs_tol=1e-8)
        assert math.isclose(origin_x, -(origin/64)/(width/64), abs_tol=1e-8)
        for y in range(4):
            for x in range(5):
                assert math.isclose(gains[y*5+x], 1+.01*x+.02*y+.05*channel, abs_tol=2e-7)


def check_gain_equivalence(directory):
    cases = (("identity", 0, 0, 64, 48), ("fullwidth", 0, 0, 64, 36),
             ("offset", 4, 4, 48, 36), ("inset", 8, 12, 32, 24))
    for cfa in range(4):
        for mw, mh in ((2, 2), (5, 4), (1, 4), (5, 1), (1, 1)):
            prefix = f"gain-cfa{cfa}-{mw}x{mh}-"
            original = gain_maps(read_tags(directory/(prefix+"legacy.dng"))[51009][2])
            if mw == mh == 2:
                assert math.isclose(sample_opcode(original[0], .25, 0), 1.25, abs_tol=1e-12)
            for name, left, top, width, height in cases:
                tags = read_tags(directory/(prefix+name+".dng"))
                assert struct.unpack("<I", tags[256][2]) == (width,)
                assert struct.unpack("<I", tags[257][2]) == (height,)
                assert struct.unpack("<4I", tags[50829][2]) == (0, 0, height, width)
                cropped = gain_maps(tags[51009][2])
                if name == "identity":
                    if mw == mh == 2:
                        assert math.isclose(sample_opcode(cropped[0], .25, 0), 1.25, abs_tol=1e-12)
                    assert cropped == original
                for channel, (base, local) in enumerate(zip(original, cropped)):
                    fields, nodes, gains = local
                    assert fields[:2] == base[0][:2]
                    assert fields[2:] == (height, width, 0, 1, 2, 2, mh, mw)
                    assert gains == base[2]
                    assert base[1] == (1/max(1, mh-1), 1/max(1, mw-1), 0, 0)
                    if mw == 1 or mh == 1:
                        for axis, n, start, scale in (
                                (0, mh, top/48, height/48), (1, mw, left/64, width/64)):
                            if n == 1:
                                assert math.isclose(nodes[axis], 1/scale, abs_tol=1e-8)
                                assert math.isclose(nodes[axis+2], -start/scale, abs_tol=1e-8)
                    points = [(x, y) for x in (0, .25, .5, .75, 1) for y in (0, .25, .5, .75, 1)]
                    points.extend(((x+.5)/width, (y+.5)/height)
                                  for y in range(fields[0], height, fields[6])
                                  for x in range(fields[1], width, fields[7]))
                    for x, y in points:
                        expected = sample_opcode(base, (left+width*x)/64, (top+height*y)/48)
                        actual = sample_opcode(local, x, y)
                        assert math.isclose(actual, expected, rel_tol=0, abs_tol=2e-7), (
                            cfa, mw, mh, name, channel, x, y, actual, expected)


def main():
    java = Path(os.environ["JAVA_HOME"]) if "JAVA_HOME" in os.environ else Path(
        shutil.which("javac")).resolve().parent.parent
    with tempfile.TemporaryDirectory(prefix="photon-night-native-") as directory:
        target = Path(directory)/"native-night-test"
        subprocess.run(["clang++", "-std=c++17", "-O1", "-g",
                        "-fsanitize=address,undefined", "-fno-omit-frame-pointer",
                        "-I"+str(HERE/"host-stubs"), "-I"+str(java/"include"),
                        "-I"+str(java/"include/linux"), str(HERE/"native_night_test.cpp"),
                        str(ROOT/"app/src/main/cpp/rawF16.cpp"), "-L"+str(java/"lib/server"),
                        "-Wl,-rpath,"+str(java/"lib/server"), "-ljvm", "-ldl", "-o", str(target)],
                       check=True)
        env = dict(os.environ, ASAN_OPTIONS="detect_leaks=0")
        subprocess.run([str(target), directory], check=True, env=env)
        for cfa in range(4):
            for origin in (0, 4):
                check_dng(Path(directory)/f"cfa{cfa}-origin{origin}.dng", cfa, origin)
        check_gain_equivalence(Path(directory))
    print("108 DNGs: RAW/crop/CFA geometry and original-vs-cropped opcode interpolation passed")


if __name__ == "__main__":
    main()
