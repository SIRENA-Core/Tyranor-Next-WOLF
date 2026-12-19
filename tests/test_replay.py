import unittest

from tools.replay import select_profile


class ReplayProfileTest(unittest.TestCase):
    def test_no_override_preserves_script(self):
        for script in ("title 0", "persist\ntitle 0", "persist 4\ntitle 0"):
            self.assertEqual(select_profile(script, None), script)

    def test_override_only_changes_first_command(self):
        script = "# persist\r\n\r\n  persist  # persist\r\ntitle 1"
        for profile in (1, 9999):
            self.assertEqual(
                select_profile(script, profile),
                f"# persist\r\n\r\n  persist {profile}  # persist\r\ntitle 1",
            )

    def test_cannot_turn_on_disk_saves_or_redirect_an_explicit_profile(self):
        for script in ("", "# persist", "title 0\npersist", "persist 1\ntitle 0"):
            with self.subTest(script=script), self.assertRaises(ValueError):
                select_profile(script, 2)

    def test_reject_invalid_number(self):
        for profile in (-1, 0, 10000):
            with self.subTest(profile=profile), self.assertRaises(ValueError):
                select_profile("persist\ntitle 0", profile)
