import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import subprocess
import shutil
import zipfile


ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("build_plugin_sdk", ROOT / "ci" / "build_plugin_sdk.py")
SDK = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(SDK)


class PluginSdkTests(unittest.TestCase):
    def test_fresh_checkout_has_no_head_and_tracked_changes_still_fail(self):
        with tempfile.TemporaryDirectory() as directory:
            checkout = Path(directory)
            SDK.run("git", "init", "--quiet", cwd=checkout)
            SDK.verify_checkout_clean(checkout)
            source = checkout / "source.txt"
            source.write_bytes(b"original\n")
            SDK.run("git", "add", "source.txt", cwd=checkout)
            SDK.run("git", "-c", "user.name=SDK Fixture", "-c",
                    "user.email=fixture@example.invalid", "commit", "--quiet",
                    "-m", "Fixture", cwd=checkout)
            SDK.verify_checkout_clean(checkout)
            source.write_bytes(b"modified\n")
            with self.assertRaisesRegex(RuntimeError, "tracked changes"):
                SDK.verify_checkout_clean(checkout)

    def test_hash_rejects_modified_artifact(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "sdk.aar"
            path.write_bytes(b"fixture")
            SDK.verify_hash(path, SDK.hashlib.sha256(b"fixture").hexdigest())
            with self.assertRaisesRegex(RuntimeError, "hash mismatch"):
                SDK.verify_hash(path, "0" * 64)

    def test_missing_platform_hash_fails_before_build(self):
        with patch.object(SDK.os, "name", "posix"), \
             patch.object(SDK.sys, "platform", "unsupported"), \
             patch.object(SDK.sys, "argv", ["build_plugin_sdk.py"]):
            with self.assertRaisesRegex(RuntimeError, "No verified combined plugin SDK artifact hash"):
                SDK.main()

    def test_pin_is_immutable_and_default_has_no_legacy_fallback(self):
        pin = json.loads((ROOT / "ci" / "plugin-sdk.json").read_text())
        self.assertRegex(pin["commit"], r"^[0-9a-f]{40}$")
        self.assertRegex(pin["tree"], r"^[0-9a-f]{40}$")
        platforms = set(pin["release_sha256"])
        self.assertTrue({"linux"} <= platforms <= {"linux", "windows"})
        for expected in pin["release_sha256"].values():
            self.assertRegex(expected, r"^[0-9a-f]{64}$")
        app_gradle = (ROOT / "app" / "build.gradle").read_text()
        plugin_gradle = (ROOT / "openvpn-plugin" / "build.gradle").read_text()
        sdk_gradle = (ROOT / "gradle" / "plugin-sdk.gradle").read_text()
        self.assertIn("apply from: rootProject.file('gradle/plugin-sdk.gradle')", app_gradle)
        self.assertIn("apply from: rootProject.file('gradle/plugin-sdk.gradle')", plugin_gradle)
        self.assertIn("pluginSdkPin.commit.take(12)", sdk_gradle)
        self.assertIn("pluginSdkPin.overlay.source_sha256.take(12)", sdk_gradle)
        self.assertIn(
            '".gradle/sdk/${pluginSdkIdentity}/build/outputs/aar/weartak-plugin-sdk-release.aar"',
            sdk_gradle,
        )
        self.assertNotIn("weartak-plugin-sdk-release.aar", app_gradle)
        self.assertNotIn("weartak-plugin-sdk-release.aar", plugin_gradle)
        self.assertNotIn("rootProject.file('weartak-plugin-sdk-release.aar')", sdk_gradle)
        self.assertIn("dependsOn tasks.named('verifyPluginSdk'), sdkNotices", sdk_gradle)
        self.assertIn("'LICENSE', 'LICENSE-ADDITIONAL-PERMISSION.md'", sdk_gradle)
        self.assertIn("implementation files(pluginSdkAarPath.get())", sdk_gradle)
        overlay = pin["overlay"]
        SDK.verify_hash(ROOT / overlay["archive"], overlay["archive_sha256"])
        SDK.verify_hash(ROOT / overlay["inventory"], overlay["source_sha256"])

    def test_overlay_is_additive_exact_and_repeatable(self):
        pin = json.loads((ROOT / "ci" / "plugin-sdk.json").read_text())
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory)
            added = SDK.apply_overlay(target, pin["overlay"])
            self.assertEqual(17, len(added))
            self.assertEqual(added, SDK.apply_overlay(target, pin["overlay"]))
            sample = target / sorted(added)[0]
            sample.write_bytes(b"modified source")
            with self.assertRaisesRegex(RuntimeError, "hash mismatch"):
                SDK.apply_overlay(target, pin["overlay"])

    def test_canonical_export_preserves_raw_blob_newlines(self):
        contents = b"line1\nline2\n"
        response = subprocess.CompletedProcess(
            [], 0, stdout=b"0" * 40 + f" blob {len(contents)}\n".encode() + contents + b"\n"
        )
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory)
            script = target / "gradlew.bat"
            script.write_bytes(b"line1\r\nline2\r\n")
            with patch.object(SDK.subprocess, "run", return_value=response) as command:
                SDK.restore_git_blob_bytes(target, {"gradlew.bat"})
                self.assertEqual(b"HEAD:gradlew.bat\n", command.call_args.kwargs["input"])
            self.assertEqual(contents, script.read_bytes())

    def test_overlay_rejects_nontransport_and_traversal_paths(self):
        for name in ("../escape.kt", "build.gradle.kts"):
            with self.subTest(name=name), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                archive = root / "overlay.zip"
                inventory = root / "overlay.sha256"
                contents = b"fixture"
                with zipfile.ZipFile(archive, "w") as source:
                    source.writestr(name, contents)
                inventory.write_bytes(
                    f"{SDK.hashlib.sha256(contents).hexdigest()}  {name}\n".encode("ascii")
                )
                overlay = {
                    "archive": archive.name,
                    "archive_sha256": SDK.hashlib.sha256(archive.read_bytes()).hexdigest(),
                    "inventory": inventory.name,
                    "source_sha256": SDK.hashlib.sha256(inventory.read_bytes()).hexdigest(),
                }
                with self.assertRaisesRegex(RuntimeError, "overlay"):
                    SDK.apply_overlay(root / "output", overlay, root=root)

    def test_build_sign_and_lint_paths_prepare_verified_sdk(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text()
        for job, end in (("build_plugin_sdk:", "android_host_regression:"),
                         ("android_host_regression:", "release_publisher_tests:"),
                         ("host_lint_debug:", "agp_resolution_diagnostic:"),
                         (".release_build:", "main_release:")):
            section = ci.split("\n" + job, 1)[1].split("\n" + end, 1)[0]
            self.assertIn("sh ci/build_plugin_sdk.sh", section)
        reg_section = ci.split("\nandroid_host_regression:", 1)[1].split("\nrelease_publisher_tests:", 1)[0]
        self.assertIn("build_plugin_sdk", reg_section)
        self.assertIn("--max-workers=3", reg_section)
        self.assertNotIn(":app:assembleDebug", reg_section)

    def test_host_services_artifact_is_duplicate_checked_and_retained_with_hashes(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text()
        self.assertIn("sh ci/verify_host_services_aar.sh", ci)
        candidate = ci.split("\nvalidate_tak_sdk_host_pair:", 1)[1].split(
            "\nrelease_publisher_tests:", 1
        )[0]
        self.assertIn("sh ci/build_plugin_sdk.sh", candidate)
        self.assertIn("sh ci/verify_host_services_aar.sh", candidate)
        self.assertIn("aegorsuch-weartak-313-ditto-host-contract", candidate)
        self.assertIn(
            "weartak-plugin-host-services-sdk/build/outputs/aar/verified-classes.sha256",
            ci,
        )
        official = ci.split("\nofficial_release:", 1)[1].split(
            "\npublish_personal_github_main:", 1
        )[0]
        self.assertIn("expire_in: never", official)
        self.assertIn(
            "weartak-plugin-host-services-sdk/build/outputs/aar/"
            "weartak-plugin-host-services-sdk-release.aar",
            official,
        )

    def test_377_candidate_is_scoped_manual_and_does_not_change_production_pin(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text()
        job = ci.split("\nqualify_weartak_377_plugin_sdk_linux_candidate:", 1)[1].split(
            "\nqualify_weartak_373_plugin_sdk_windows_candidate:", 1
        )[0]
        self.assertIn("SDK_COMMIT=91aaf513fa8c5a364179f49171e4eb5b44e2eb84", job)
        self.assertIn("SDK_TREE=7d9e38eefd709c5aad67c3f7d856b7c9cd526325", job)
        self.assertIn("sh ci/build_plugin_sdk.sh --checksum-only", job)
        self.assertIn("trap 'cp \"$PIN_BACKUP\" ci/plugin-sdk.json", job)
        self.assertIn("candidate_only:true, publishing:false", job)
        self.assertIn("sha256sum -c SHA256SUMS", job)
        self.assertIn("weartak-377-sdk-candidate/", job)
        self.assertIn("access: developer", job)
        self.assertIn("when: on_success", job)
        self.assertIn("when: manual", job)
        self.assertIn("when: never", job)
        self.assertIn('CI_MERGE_REQUEST_SOURCE_PROJECT_ID == "6739"', job)
        self.assertIn('CI_MERGE_REQUEST_PROJECT_ID == "6739"', job)
        self.assertNotIn("CI_MERGE_REQUEST_TARGET_PROJECT_ID", job)
        self.assertIn('CI_MERGE_REQUEST_SOURCE_BRANCH_NAME == "aegorsuch-weartak-377-receipts"', job)
        self.assertNotIn("release_sha256", job)

    def test_438_candidates_are_manual_scoped_and_non_publishing(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text()
        linux = ci.split("\nqualify_weartak_438_plugin_sdk_linux_candidate:", 1)[1].split(
            "\nqualify_weartak_438_plugin_sdk_windows_candidate:", 1
        )[0]
        windows = ci.split("\nqualify_weartak_438_plugin_sdk_windows_candidate:", 1)[1].split(
            "\nvalidate_tak_sdk_host_pair:", 1
        )[0]
        self.assertIn(f"SDK_COMMIT={SDK.WEARTAK_438_SDK_COMMIT}", linux)
        self.assertIn(f"SDK_TREE={SDK.WEARTAK_438_SDK_TREE}", linux)
        self.assertIn("sh ci/build_plugin_sdk.sh --checksum-only", linux)
        self.assertIn("trap 'cp \"$PIN_BACKUP\" ci/plugin-sdk.json", linux)
        self.assertIn("candidate_only:true, review_required:true, publishing:false", linux)
        self.assertIn("sha256sum -c SHA256SUMS", linux)
        self.assertIn('CI_MERGE_REQUEST_SOURCE_PROJECT_ID == "6739"', linux)
        self.assertIn('CI_MERGE_REQUEST_PROJECT_ID == "6739"', linux)
        self.assertIn('CI_MERGE_REQUEST_SOURCE_BRANCH_NAME == "aegorsuch-weartak-438-tak-gpt-host"', linux)
        self.assertIn("python ci/build_plugin_sdk.py --candidate-438-hash", windows)
        self.assertIn('CI_COMMIT_BRANCH == "main"', windows)
        self.assertIn('CI_COMMIT_REF_PROTECTED == "true"', windows)
        for job in (linux, windows):
            self.assertIn("GIT_STRATEGY: clone", job)
            self.assertIn("cache: []", job)
            self.assertIn("dependencies: []", job)
            self.assertIn("access: developer", job)
            self.assertIn("when: on_success", job)
            self.assertIn("when: manual", job)
            self.assertIn("when: never", job)
            self.assertNotIn("release_sha256", job)

    def test_nearby_drop_candidates_are_protected_manual_and_non_publishing(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text()
        linux = ci.split("\nqualify_nearby_drop_sdk_linux_candidate:", 1)[1].split(
            "\nqualify_nearby_drop_sdk_windows_candidate:", 1
        )[0]
        windows = ci.split("\nqualify_nearby_drop_sdk_windows_candidate:", 1)[1].split(
            "\nqualify_weartak_438_plugin_sdk_linux_candidate:", 1
        )[0]
        self.assertIn(f"SDK_COMMIT={SDK.NEARBY_DROP_SDK_COMMIT}", linux)
        self.assertIn(f"SDK_TREE={SDK.NEARBY_DROP_SDK_TREE}", linux)
        self.assertIn("sh ci/build_plugin_sdk.sh --checksum-only", linux)
        self.assertIn("trap 'cp \"$PIN_BACKUP\" ci/plugin-sdk.json", linux)
        self.assertIn("candidate_only:true, review_required:true, publishing:false", linux)
        self.assertIn("sha256sum -c SHA256SUMS", linux)
        self.assertIn("python ci/build_plugin_sdk.py --candidate-nearby-drop-hash", windows)
        for job in (linux, windows):
            self.assertIn('CI_COMMIT_BRANCH == "main"', job)
            self.assertIn('CI_COMMIT_REF_PROTECTED == "true"', job)
            self.assertIn('CI_PROJECT_ID == "6739"', job)
            self.assertIn("GIT_STRATEGY: clone", job)
            self.assertIn("cache: []", job)
            self.assertIn("dependencies: []", job)
            self.assertIn("access: developer", job)
            self.assertIn("when: manual", job)
            self.assertIn("when: never", job)
            self.assertNotIn("release_sha256", job)
        shell = (ROOT / "ci" / "build_plugin_sdk.sh").read_text()
        candidate = shell.split('if [ "$CHECKSUM_ONLY" -eq 1 ]; then', 1)[1].split("\nelse", 1)[0]
        for flag in ("--rerun-tasks", "--no-build-cache", "--no-configuration-cache"):
            self.assertIn(flag, candidate)

    def test_android_bootstrap_uses_existing_shell_tools(self):
        helper = ROOT / "ci" / "build_plugin_sdk.sh"
        shell = shutil.which("sh")
        if not shell:
            git = shutil.which("git")
            shell = str(Path(git).resolve().parents[1] / "usr" / "bin" / "sh.exe") if git else None
        self.assertTrue(shell and Path(shell).is_file(), "POSIX shell required")
        subprocess.run([shell, "-n", str(helper)], check=True)
        text = helper.read_text()
        for invariant in ("ci/plugin-sdk.json", "core.autocrlf=false", "HEAD^{tree}",
                          "sha256sum -c -", "assembleRelease", "diff --quiet HEAD"):
            self.assertIn(invariant, text)


if __name__ == "__main__":
    unittest.main()
