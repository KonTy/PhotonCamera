"""Run an isolated PMA110 hardware encode test and check the decoded binary ruler."""

import fcntl
import hashlib
import os
import re
import subprocess as sp
import tempfile
from pathlib import Path

from edges import UI, clients, conditions, sh


def verify(path, frames):
    raw = sp.check_output(
        [
            "ffmpeg",
            "-v",
            "error",
            "-xerror",
            "-i",
            path,
            "-vf",
            "crop=384:32:0:0,scale=12:1:flags=area,format=gray",
            "-fps_mode",
            "passthrough",
            "-f",
            "rawvideo",
            "-",
        ],
        timeout=90,
    )
    ids = [
        sum((v > 128) << k for k, v in enumerate(raw[i : i + 12]))
        for i in range(0, len(raw), 12)
    ]
    assert len(raw) == frames * 12 and ids == list(range(frames)), ids[:20]


def run(folder):
    sdk = Path(os.environ["ANDROID_HOME"])
    jar = sdk / "platforms/android-36/android.jar"
    sp.run(
        [
            "javac",
            "--release",
            "17",
            "-cp",
            jar,
            "-d",
            folder,
            Path(__file__).with_name("EncoderBurst.java"),
        ],
        check=True,
    )
    sp.run(
        [
            sdk / "build-tools/37.0.0/d8",
            "--min-api",
            "35",
            "--lib",
            jar,
            "--output",
            folder,
            folder / "EncoderBurst.class",
        ],
        check=True,
    )
    dex = folder / "classes.dex"
    with open("/tmp/oppo-device.lock", "a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        assert sh("getprop ro.product.model") == "PMA110"
        assert "Active Camera Clients:\n[]" in clients()
        assert not sh('dumpsys audio | grep -Ei "source:.*active:true" || true')
        remote = sh("mktemp -d /data/local/tmp/photon-burst.XXXXXX")
        assert re.fullmatch(r"/data/local/tmp/photon-burst\.[a-zA-Z0-9]{6}", remote)
        try:
            UI["adb"]("push", str(dex), remote + "/classes.dex")
            sh(f"chmod 400 {remote}/classes.dex")
            assert (
                sh(f"sha256sum {remote}/classes.dex").split()[0]
                == hashlib.sha256(dex.read_bytes()).hexdigest()
            )
            for width, height, fps, rate in [
                (1920, 1080, 480, 100),
                (1280, 720, 480, 50),
                (1920, 1080, 240, 50),
                (1920, 1080, 120, 30),
            ]:
                for codec in ("hevc", "avc"):
                    conditions()
                    args = f"{codec} {width} {height} {fps} {rate}"
                    print(
                        args,
                        sh(
                            f"CLASSPATH={remote}/classes.dex app_process /system/bin EncoderBurst {args} {remote}/test.mp4"
                        ),
                    )
                    path = folder / "test.mp4"
                    UI["adb"]("pull", remote + "/test.mp4", str(path))
                    verify(path, 2 * fps)
                    print("Verified", 2 * fps, "decoded IDs")
                    sh(f"rm {remote}/test.mp4")
        finally:
            sh(f"rm -f {remote}/test.mp4 {remote}/classes.dex && rmdir {remote}")


if __name__ == "__main__":
    if not __debug__:
        raise RuntimeError("Assertions required")
    with tempfile.TemporaryDirectory() as tmp:
        run(Path(tmp))
