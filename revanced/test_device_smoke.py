import unittest
from xml.etree import ElementTree

from device_smoke import PACKAGE, foreground_activity, screen_state, verdict


def screen(*labels, package=PACKAGE):
    root = ElementTree.Element("hierarchy")
    for label in labels:
        ElementTree.SubElement(root, "node", {"package": package, "text": label})
    return ElementTree.tostring(root)


class DeviceSmokeTest(unittest.TestCase):
    def test_warning_codes_only_in_warning_context(self):
        self.assertEqual(screen_state(screen("변조", "401", "402", "14012")), ["integrity_warning", "401", "402"])
        self.assertEqual(screen_state(screen("HTTP 401", "로그인")), ["login"])
        self.assertEqual(screen_state(screen("변조", "402", package="unrelated")), ["other_screen"])

    def test_network_dialog_over_login(self):
        self.assertEqual(screen_state(screen("로그인", "네트워크 상태를 확인해주세요")), ["network_error"])

    def test_kitkat_and_newer_activity_names(self):
        for field in ["mResumedActivity:", "topResumedActivity="]:
            self.assertEqual(foreground_activity(f"  {field} ActivityRecord{{c8 u0 {PACKAGE}/.LoginActivity t3}}"),
                             (PACKAGE, ".LoginActivity"))
        self.assertIsNone(foreground_activity(f"  mLastPausedActivity: {PACKAGE}/.LoginActivity"))

    def test_two_launches(self):
        warning = ["integrity_warning", "401", "integrity_warning", "402"]
        self.assertEqual(verdict([warning, warning]), "warning_on_both_launches")
        self.assertEqual(verdict([warning + ["login"], ["login"]]), "login_visible_on_both_launches")
        self.assertEqual(verdict([["login"], ["login", "ui_unavailable"]]), "inconclusive")
        self.assertEqual(verdict([["login"], ["network_error", "login"]]), "network_error")
        self.assertEqual(verdict([["outside_app"], ["launch_error"]]), "launch_error")


if __name__ == "__main__":
    unittest.main()
