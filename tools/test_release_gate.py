"""Offline regression checks for the same release policy used before publishing."""
import json
import re
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from release_gate import ROOT, current_summary, check_manifest, checksum_lines, passed_ci, reports


class ReleaseGateTest(unittest.TestCase):
    def test_about_summary_matches_the_build(self):
        config = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        version, = re.findall(r'^\s*versionName\s*=\s*"([^"]+)"', config, re.M)
        self.assertTrue(current_summary(version))
        with self.assertRaises(ValueError):
            current_summary(version + "-stale")

    def setUp(self):
        self.apk = dict(applicationId="com.traveler.next", versionName="14.0.0", versionCode=100,
                        minSdk=26, apkBytes=90, sha256="a" * 64, apkUrl="https://github.com/u.apk",
                        variants={"arm64-v8a": dict(sha256="b" * 64, apkBytes=40,
                                                    apkUrl="https://github.com/a.apk")})

    def validate(self, data, previous=99):
        check_manifest(json.dumps(data).encode(), self.apk, "com.traveler.next", "14.0.0", 100, 26, previous)

    def test_signed_pair_and_notes(self):
        self.validate(self.apk)
        self.assertEqual(len(checksum_lines(self.apk, b"notes", b"data")), 4)
        self.assertNotEqual(checksum_lines(self.apk, b"old", b"data"),
                            checksum_lines(self.apk, b"new", b"data"))

    def test_reject_wrong_package_or_version_even_with_matching_manifest(self):
        for key, value in (("applicationId", "com.traveler.threed.next"), ("versionName", "13.0.0"),
                           ("versionCode", 101), ("minSdk", 28)):
            with self.subTest(key=key), self.assertRaises(ValueError):
                altered = dict(self.apk, **{key: value})
                check_manifest(json.dumps(altered).encode(), altered, "com.traveler.next", "14.0.0", 100, 26, 99)
        with self.assertRaises(ValueError):
            self.validate(self.apk, previous=100)

    def test_reject_stale_hash_url_size_or_variant(self):
        for key, value in (("sha256", "f" * 64), ("apkUrl", "https://example.org/test.apk"),
                           ("apkBytes", 11), ("variants", {})):
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.validate(dict(self.apk, **{key: value}))
        arm = dict(self.apk["variants"]["arm64-v8a"], sha256="a" * 64)
        with self.assertRaises(ValueError):
            self.validate(dict(self.apk, variants={"arm64-v8a": arm}))

    def test_require_current_green_run(self):
        run = dict(headSha="abc", status="completed", conclusion="success")
        passed_ci([run], "abc")
        for bad in ([], [dict(run, headSha="old")], [dict(run, status="in_progress")],
                    [dict(run, conclusion="failure")], [dict(run, conclusion="cancelled")]):
            with self.subTest(runs=bad), self.assertRaises(ValueError):
                passed_ci(bad, "abc")

    def test_fail_closed_on_empty_incomplete_failed_skipped_or_lint_error(self):
        with TemporaryDirectory() as temp:
            root = Path(temp)
            suite = root / "test-results/testDebugUnitTest/TEST-example.xml"
            lint = root / "reports/lint-results-debug.xml"
            suite.parent.mkdir(parents=True)
            lint.parent.mkdir()
            lint.write_text("<issues/>")
            with self.assertRaises(ValueError):
                reports(root)
            passing = '<testsuite tests="1" errors="0" failures="0" skipped="0"><testcase/></testsuite>'
            for field in ("tests", "errors", "failures", "skipped"):
                with self.subTest(field=field), self.assertRaises(ValueError):
                    suite.write_text(passing.replace(f'{field}="', f'{field}="1'))
                    reports(root)
            suite.write_text(passing)
            reports(root)
            lint.write_text('<issues><issue severity="Error" id="Example"/></issues>')
            with self.assertRaises(ValueError):
                reports(root)


if __name__ == "__main__":
    unittest.main()
