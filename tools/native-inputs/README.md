# Offline native inputs

`provision.py` restores the exact four pinned native headers and the 230-file
OpenCV panorama package required by `app/src/main/cpp/CMakeLists.txt`.

These inputs are committed to the repository, so a normal checkout builds
without this tool. Use it to verify an offline bundle or to restore the inputs
into a checkout that lacks them.

It has no network path. Before copying, it verifies the complete relative path
set, every SHA256, the OpenCV file count and byte count, and the absence of
extra files in managed roots. Restore refuses to overwrite an existing target
path.

```bash
python3 tools/native-inputs/provision.py verify /path/to/offline-bundle
python3 tools/native-inputs/provision.py restore \
    /path/to/offline-bundle /path/to/clean-checkout
```

The bundle layout mirrors the repository:

```text
app/src/main/cpp/deps/archive.h
app/src/main/cpp/deps/archive_entry.h
app/src/main/cpp/deps/technicallyflac.h
app/src/main/cpp/deps/tiny_dng_writer.h
app/src/main/cpp/opencv/arm64-v8a/...
```

The OpenCV subtree must contain its exact retained `OPENCV_MANIFEST.txt`.
Historical absolute paths inside that retained manifest are not copied into
Git-visible documentation. See `PROVENANCE.txt`.
