"""Rebuild an APV recording that was never stopped (crash, kill, battery): no moov atom.

Each APV picture starts with its own size and the signature aPv1, so pictures are found
and checked without the MP4 index. Frame times are not stored there: give the recorded
fps. Sound comes from the .aac file the app writes next to an unfinished take.
The input is only read; the output must not exist.
"""

import argparse
import mmap
import struct
import subprocess as sp
import tempfile
from pathlib import Path

SIGNATURE = b"aPv1"


def access_units(data):
    """Yield (start, end) of every complete picture, including its 4-byte size."""
    size = len(data)
    at = data.find(SIGNATURE)
    while at >= 0:
        following = at + 1
        if at >= 4:
            (length,) = struct.unpack_from(">I", data, at - 4)
            end = at + length
            if 8 < length and end <= size:
                unit = at + 4
                while unit + 4 <= end:
                    (step,) = struct.unpack_from(">I", data, unit)
                    if step == 0 or unit + 4 + step > end:
                        break
                    unit += 4 + step
                if unit == end:
                    yield at - 4, end
                    following = end
        at = data.find(SIGNATURE, following)


def extract(source, raw):
    count = 0
    with (
        open(source, "rb") as file,
        mmap.mmap(file.fileno(), 0, access=mmap.ACCESS_READ) as data,
    ):
        with open(raw, "wb") as out:
            for start, end in access_units(data):
                out.write(data[start:end])
                count += 1
    return count


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path, help="new .mp4 or .mov")
    parser.add_argument(
        "--fps", required=True, help="frame rate the take was recorded at"
    )
    parser.add_argument("--audio", type=Path, help="the take's .aac file")
    parser.add_argument(
        "--color", choices=["sdr", "hdr10", "hlg10"], default="sdr", help="as recorded"
    )
    args = parser.parse_args()
    if args.output.exists():
        parser.error(f"{args.output} exists")
    with tempfile.TemporaryDirectory(dir=args.output.parent) as tmp:
        raw = Path(tmp) / "video.apv"
        frames = extract(args.source, raw)
        if not frames:
            raise SystemExit("No complete APV pictures found")
        command = ["ffmpeg", "-nostdin", "-v", "error", "-n"]
        command += ["-framerate", args.fps, "-f", "apv", "-i", str(raw)]
        if args.audio:
            command += ["-i", str(args.audio), "-map", "0:v", "-map", "1:a"]
        command += ["-c", "copy"]
        if args.color != "sdr":
            transfer = "smpte2084" if args.color == "hdr10" else "arib-std-b67"
            command += ["-color_primaries", "bt2020", "-color_trc", transfer]
            command += ["-colorspace", "bt2020nc", "-movflags", "+write_colr"]
        sp.run([*command, str(args.output)], check=True)
    print(f"Recovered {frames} pictures into {args.output}")


if __name__ == "__main__":
    main()
