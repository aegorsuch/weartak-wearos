import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from ci import local_sdk_candidate as c


class LocalCandidateTests(unittest.TestCase):
    def test_only_real_local_windows_context_with_existing_source_is_allowed(self):
        with tempfile.TemporaryDirectory() as temp:
            source = Path(temp)
            c.validate_context("win32", {}, source)
            for platform, env, path in (
                ("linux", {}, source), ("win32", {"CI": "true"}, source),
                ("win32", {"CI_COMMIT_SHA": "a" * 40}, source),
                ("win32", {}, None),
            ):
                with self.assertRaises(RuntimeError):
                    c.validate_context(platform, env, path)

    def test_candidate_cannot_download_sdk_or_reuse_gradle_task_outputs(self):
        args = c.candidate_arguments("gradlew.bat")
        for flag in ("--offline", "-Pandroid.builder.sdkDownload=false", "--rerun-tasks",
                     "--no-build-cache", "--no-configuration-cache"):
            self.assertIn(flag, args)
        self.assertIn("assembleRelease", args)

    def test_mismatched_independent_hashes_are_not_accepted(self):
        with self.assertRaisesRegex(RuntimeError, "not byte-identical"):
            c.compare_candidates([{"aar_sha256": "a" * 64}, {"aar_sha256": "b" * 64}])

    def test_two_independent_checkouts_emit_candidate_only_without_runtime_pin_change(self):
        for contents in ([b"same aar", b"same aar"], [b"first aar", b"second aar"]):
            with self.subTest(reproducible=contents[0] == contents[1]), \
                    tempfile.TemporaryDirectory() as temp:
                root = Path(temp)
                (root / "ci").mkdir()
                pin = dict(repository=c.sdk.TAK_GOV_SDK_REPOSITORY, commit="a" * 40,
                           tree="b" * 40, overlay={}, release_sha256={"linux": "c" * 64})
                path = root / "ci/plugin-sdk.json"
                path.write_text(json.dumps(pin))
                before = path.read_bytes()
                output = root / "candidate"
                def checkout(target, *args):
                    aar = target / "build/outputs/aar/weartak-plugin-sdk-release.aar"
                    aar.parent.mkdir(parents=True)
                    aar.write_bytes(contents[checkout.number])
                    checkout.number += 1
                checkout.number = 0
                with patch.object(c, "validate_context"), \
                        patch.object(c, "preflight", return_value='openjdk version "17.0"'), \
                        patch.object(c.platform, "platform", return_value="Windows fixture"), \
                        patch.object(c, "checkout_source", side_effect=checkout) as prepared, \
                        patch.object(c.sdk, "run", return_value="d" * 40), \
                        patch.object(c.subprocess, "run", return_value=subprocess.CompletedProcess([], 0)), \
                        patch.dict(os.environ, {}, clear=True), patch("builtins.print"):
                    if contents[0] == contents[1]:
                        c.build(root, output, root=root)
                    else:
                        with self.assertRaisesRegex(RuntimeError, "not byte-identical"):
                            c.build(root, output, root=root)
                self.assertEqual(prepared.call_count, 2)
                self.assertNotEqual(prepared.call_args_list[0].args[0], prepared.call_args_list[1].args[0])
                self.assertEqual(path.read_bytes(), before)
                self.assertFalse((root / ".gradle/sdk").exists())
                report = json.loads((output / "candidate.json").read_text())
                self.assertTrue(report["candidate_only"])
                self.assertTrue(report["review_required"])
                self.assertFalse(report["publishing"])
                self.assertEqual(report["status"], "reproducible-candidate"
                                 if contents[0] == contents[1] else "failed")
                self.assertEqual(report["runs"][0]["aar_sha256"], hashlib.sha256(contents[0]).hexdigest())

    def test_failure_excerpt_removes_credentials(self):
        result = subprocess.CompletedProcess([], 1, "password=secret-example", "")
        self.assertNotIn("secret-example", c.failure_excerpt(result, {"ARTIFACTORY_PASSWORD": "secret-example"}))

    def test_pin_change_after_identical_builds_marks_report_failed(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / "ci").mkdir()
            path = root / "ci/plugin-sdk.json"
            path.write_text(json.dumps(dict(repository=c.sdk.TAK_GOV_SDK_REPOSITORY,
                                            commit="a" * 40, tree="b" * 40, overlay={})))
            def checkout(target, *args):
                aar = target / "build/outputs/aar/weartak-plugin-sdk-release.aar"
                aar.parent.mkdir(parents=True)
                aar.write_bytes(b"identical candidate")
            def compare(runs):
                path.write_text("changed pin during build")
                return runs[0]["aar_sha256"]
            with patch.object(c, "validate_context"), \
                    patch.object(c, "preflight", return_value='openjdk version "17.0"'), \
                    patch.object(c.platform, "platform", return_value="Windows fixture"), \
                    patch.object(c, "checkout_source", side_effect=checkout), \
                    patch.object(c.sdk, "run", return_value="d" * 40), \
                    patch.object(c, "compare_candidates", side_effect=compare), \
                    patch.object(c.subprocess, "run", return_value=subprocess.CompletedProcess([], 0)), \
                    patch.dict(os.environ, {}, clear=True):
                with self.assertRaisesRegex(RuntimeError, "Runtime pin changed"):
                    c.build(root, root / "candidate", root=root)
            report = json.loads((root / "candidate/candidate.json").read_text())
            self.assertEqual(report["status"], "failed")


if __name__ == "__main__":
    unittest.main()
