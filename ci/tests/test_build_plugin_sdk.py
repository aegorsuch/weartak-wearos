import unittest
import tempfile
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from ci import build_plugin_sdk as builder


class WindowsCandidateChecksumContextTests(unittest.TestCase):
    def setUp(self):
        self.environment = {
            "CI": "true",
            "CI_SERVER_HOST": "git.tak.gov",
            "CI_PROJECT_ID": "6739",
            "CI_PROJECT_PATH": "core/weartak-core/wearos-tak-civ",
            "CI_COMMIT_BRANCH": "main",
            "CI_COMMIT_REF_PROTECTED": "true",
            "CI_PIPELINE_SOURCE": "push",
            "CI_JOB_ID": "8049000",
            "CI_PIPELINE_ID": "1892700",
        }

    def test_only_protected_core_main_pipeline_is_allowed(self):
        builder.validate_candidate_context("windows", self.environment)

    def test_candidate_build_is_forced_uncached_but_normal_build_is_unchanged(self):
        candidate = builder.build_arguments("gradlew.bat", candidate=True)
        normal = builder.build_arguments("gradlew.bat")
        for flag in ("--rerun-tasks", "--no-build-cache", "--no-configuration-cache"):
            self.assertIn(flag, candidate)
            self.assertNotIn(flag, normal)

    def test_local_source_build_disables_network_dependency_resolution(self):
        self.assertIn("--offline", builder.build_arguments("gradlew.bat", offline=True))
        self.assertNotIn("--offline", builder.build_arguments("gradlew.bat"))

    def test_rejects_non_windows_execution(self):
        with self.assertRaises(RuntimeError):
            builder.validate_candidate_context("linux", self.environment)

    def test_rejects_unprotected_or_untrusted_pipeline_context(self):
        for key, value in [
            ("CI_COMMIT_REF_PROTECTED", "false"),
            ("CI_COMMIT_BRANCH", "feature"),
            ("CI_PROJECT_ID", "other"),
            ("CI_PIPELINE_SOURCE", "merge_request_event"),
            ("CI_SERVER_HOST", "example.invalid"),
        ]:
            with self.subTest(key=key, value=value):
                environment = dict(self.environment)
                environment[key] = value
                with self.assertRaises(RuntimeError):
                    builder.validate_candidate_context("windows", environment)

    def test_requires_ci_job_and_pipeline_provenance(self):
        for key in ("CI_JOB_ID", "CI_PIPELINE_ID"):
            with self.subTest(key=key):
                environment = dict(self.environment)
                environment.pop(key)
                with self.assertRaises(RuntimeError):
                    builder.validate_candidate_context("windows", environment)

    def test_438_candidate_cannot_run_outside_protected_ci(self):
        with patch.object(builder.sys, "argv", ["build_plugin_sdk.py", "--candidate-438-hash"]), \
             patch.dict(builder.os.environ, {}, clear=True):
            with self.assertRaises(RuntimeError):
                builder.main()

    def test_candidate_flags_are_mutually_exclusive(self):
        with patch.object(builder.sys, "argv",
                          ["build_plugin_sdk.py", "--candidate-hash", "--candidate-438-hash"]):
            with self.assertRaises(SystemExit):
                builder.main()

    def test_438_mode_fetches_only_the_hard_coded_revision(self):
        environment = dict(self.environment, CI_COMMIT_SHA="a" * 40)
        with tempfile.TemporaryDirectory() as directory:
            with patch.object(builder.sys, "argv", ["build_plugin_sdk.py", "--candidate-438-hash"]), \
                 patch.object(builder.sys, "platform", "windows"), \
                 patch.dict(builder.os.environ, environment, clear=True), \
                 patch.object(builder.tempfile, "TemporaryDirectory", return_value=SimpleNamespace(name=directory)), \
                 patch.object(builder, "run", return_value=builder.TAK_GOV_SDK_REPOSITORY), \
                 patch.object(builder, "verify_checkout_clean"), \
                 patch.object(builder, "verify_candidate_core_checkout") as core_check, \
                 patch.object(builder, "fetch_source", side_effect=RuntimeError("stop before fetch")) as fetch:
                with self.assertRaisesRegex(RuntimeError, "stop before fetch"):
                    builder.main()
                core_check.assert_called_once_with(builder.ROOT, environment["CI_COMMIT_SHA"])
                self.assertEqual(fetch.call_args.args[2], builder.WEARTAK_438_SDK_COMMIT)
                self.assertEqual(builder.WEARTAK_438_SDK_TREE, "6c68cd240213980af9d2a9caf2352440c11b3114")

    def test_nearby_drop_candidate_requires_protected_ci_and_fixed_revision(self):
        with patch.object(builder.sys, "argv", ["build_plugin_sdk.py", "--candidate-nearby-drop-hash"]), \
             patch.dict(builder.os.environ, {}, clear=True):
            with self.assertRaises(RuntimeError):
                builder.main()
        environment = dict(self.environment, CI_COMMIT_SHA="a" * 40)
        with tempfile.TemporaryDirectory() as directory:
            with patch.object(builder.sys, "argv", ["build_plugin_sdk.py", "--candidate-nearby-drop-hash"]), \
                 patch.object(builder.sys, "platform", "windows"), \
                 patch.dict(builder.os.environ, environment, clear=True), \
                 patch.object(builder.tempfile, "TemporaryDirectory", return_value=SimpleNamespace(name=directory)), \
                 patch.object(builder, "run", return_value=builder.TAK_GOV_SDK_REPOSITORY), \
                 patch.object(builder, "verify_checkout_clean"), \
                 patch.object(builder, "verify_candidate_core_checkout") as core_check, \
                 patch.object(builder, "fetch_source", side_effect=RuntimeError("stop before fetch")) as fetch:
                with self.assertRaisesRegex(RuntimeError, "stop before fetch"):
                    builder.main()
                core_check.assert_called_once_with(builder.ROOT, environment["CI_COMMIT_SHA"])
                self.assertEqual(fetch.call_args.args[2], builder.NEARBY_DROP_SDK_COMMIT)
                self.assertEqual(builder.NEARBY_DROP_SDK_TREE, "d0c7a05f2149d55bcfe984d823714d542509d23b")

    def test_438_core_checkout_must_match_ci_commit_and_be_clean(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            builder.run("git", "init", "--quiet", cwd=root)
            (root / "tracked").write_text("original", encoding="utf-8")
            builder.run("git", "add", "tracked", cwd=root)
            builder.run("git", "-c", "user.name=SDK Fixture", "-c",
                        "user.email=fixture@example.invalid", "commit", "--quiet",
                        "-m", "Fixture", cwd=root)
            commit = builder.run("git", "rev-parse", "HEAD", cwd=root)
            builder.verify_candidate_core_checkout(root, commit)
            with self.assertRaisesRegex(RuntimeError, "does not match"):
                builder.verify_candidate_core_checkout(root, "0" * 40)
            (root / "untracked").write_text("unexpected", encoding="utf-8")
            with self.assertRaisesRegex(RuntimeError, "not clean"):
                builder.verify_candidate_core_checkout(root, commit)
            (root / "untracked").unlink()
            (root / "tracked").write_text("modified", encoding="utf-8")
            with self.assertRaisesRegex(RuntimeError, "not clean"):
                builder.verify_candidate_core_checkout(root, commit)
