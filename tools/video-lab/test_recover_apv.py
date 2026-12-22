import struct
import unittest

from recover_apv import access_units


def picture(*payloads):
    body = b"aPv1" + b"".join(struct.pack(">I", len(p)) + p for p in payloads)
    return struct.pack(">I", len(body)) + body


class RecoverApvTest(unittest.TestCase):
    def test_finds_whole_pictures_between_audio_and_drops_the_truncated_tail(self):
        first = picture(b"frame-one", b"meta")
        second = picture(b"contains aPv1 inside")
        data = b"header" + first + b"aac-bytes aPv1 junk" + second + first[:-3]
        self.assertEqual([data[a:b] for a, b in access_units(data)], [first, second])


if __name__ == "__main__":
    unittest.main()
