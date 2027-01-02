#!/usr/bin/env python3
"""Run with: python3 -m unittest discover -s scripts -p 'test_handset_*.py'"""
import os, unittest
from unittest import mock

import handset_checks as c


class JudgingRules(unittest.TestCase):
    def test_black_picture_fails_when_lit_and_is_not_judged_when_dark(self):
        notes = []
        with mock.patch.dict(os.environ, {'PHOTON_DARK': '0'}):
            self.assertEqual(['black'], c.black('black', notes))
        with mock.patch.dict(os.environ, {'PHOTON_DARK': '1'}):
            self.assertEqual([], c.black('black', notes))
        self.assertEqual(['black'], notes)
        self.assertEqual('NOT JUDGED', c.verdict([], notes))
        self.assertEqual('FAIL', c.verdict(['x'], notes))
        self.assertEqual('PASS', c.verdict([], []))

    def test_chip_may_abbreviate_the_menu_label(self):
        self.assertTrue(c.setting_kept(['RANGE HLG'], 'RANGE', 'HLG10'))
        self.assertTrue(c.setting_kept(['RES 200 MP'], 'RES', '200'))
        self.assertTrue(c.setting_kept(['FPS 60 fps'], 'FPS', '60 fps'))
        self.assertFalse(c.setting_kept(['RES 3840x2160'], 'RES', '7680x4320'))
        self.assertFalse(c.setting_kept([], 'RES', '50 MP'))
        self.assertTrue(c.setting_kept(['RES 12.5 MP'], 'RES', '12'))
        self.assertFalse(c.setting_kept(['BITRATE 20 Mbit/s'], 'BITRATE', '200 Mbit/s'))
        self.assertFalse(c.setting_kept(['CODEC H.265'], 'CODEC', 'H.265 10-bit'))
        self.assertFalse(c.setting_kept(['CODEC H.265 10-bit'], 'CODEC', 'H.265 8-bit'))

    def test_only_harmless_commands_are_repeated(self):
        self.assertTrue(c.safe_to_repeat(('shell', 'input keyevent WAKEUP; wm dismiss-keyguard')))
        self.assertTrue(c.safe_to_repeat(('pull', 'a', 'b')))
        self.assertTrue(c.safe_to_repeat(('shell', 'ls /sdcard')))
        self.assertFalse(c.safe_to_repeat(('shell', 'input tap 1 2')))
        self.assertFalse(c.safe_to_repeat(('shell', 'rm x')))

    def test_exit_code(self):
        with mock.patch.object(c, 'UNJUDGED', []):
            self.assertEqual(0, c.exit_code(0))
            self.assertEqual(1, c.exit_code(2))
        with mock.patch.object(c, 'UNJUDGED', ['dark']):
            self.assertEqual(c.EXIT_NOT_JUDGED, c.exit_code(0))
            self.assertEqual(1, c.exit_code(1))

    def test_speed_budget(self):
        budgets = {'shot': {'median': 1.0, 'worst': 2.0}}
        self.assertEqual([], c.over_budget('shot', [0.5, 0.9, 1.9], budgets))
        self.assertEqual(1, len(c.over_budget('shot', [1.5, 1.5, 1.5], budgets)))
        self.assertEqual(1, len(c.over_budget('shot', [0.5, 0.5, 2.5], budgets)))
        self.assertEqual(1, len(c.over_budget('shot', [0.5, None], budgets)))
        self.assertEqual(1, len(c.over_budget('shot', [], budgets)))
        self.assertEqual(1, len(c.over_budget('unknown', [0.1], budgets)))

    def test_hyperlapse_length_size_and_rate(self):
        good = dict(width=3840, height=2160, frames=60, duration=2.0)
        self.assertEqual([], c.hyperlapse_problems(good, 60, 30, (3840, 2160)))
        self.assertEqual(1, len(c.hyperlapse_problems(dict(good, frames=20, duration=0.67), 60, 30, (3840, 2160))))
        self.assertEqual(1, len(c.hyperlapse_problems(good, 60, 30, (1920, 1080))))
        self.assertEqual(1, len(c.hyperlapse_problems(dict(good, duration=6.0), 60, 30, (3840, 2160))))

    def test_only_a_lost_process_is_a_restart(self):
        self.assertEqual([], c.restarted({'a': '1 2'}, {'a': '2 1 3'}))
        self.assertEqual(1, len(c.restarted({'a': '1 2'}, {'a': '1 4'})))


if __name__ == '__main__':
    unittest.main()
