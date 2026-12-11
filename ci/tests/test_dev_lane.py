import contextlib
import hashlib
import io
import json
import os
from pathlib import Path
import subprocess
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch
import zipfile

from ci import dev_lane as d


class DevLaneTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "work"
        self.root.mkdir()

    def test_build_has_only_host_debug_task_and_keeps_warm_state(self):
        args = d.gradle_args(self.root, "arm64-v8a", Path("sdk.aar"))
        self.assertEqual([a for a in args if a.startswith(":")], [":app:assembleDebug"])
        self.assertIn("--daemon", args)
        self.assertIn("--build-cache", args)
        self.assertIn("--offline", args)
        self.assertIn("-Pandroid.builder.sdkDownload=false", args)
        self.assertIn("-PweartakDebugAbi=arm64-v8a", args)
        self.assertFalse(any("clean" in a or "Release" in a for a in args))

    def test_watch_abi_uses_default_gradle_split(self):
        args = d.gradle_args(self.root, "armeabi-v7a", Path("sdk.aar"))
        self.assertEqual(args[-1], ":app:assembleDebug")
        self.assertFalse(any(arg.startswith("-PweartakDebugAbi=") for arg in args))
        self.assertIn("-PweartakDebugAbi=x86_64", d.gradle_args(self.root, "x86_64", Path("sdk.aar")))
        with self.assertRaisesRegex(d.DevError, "Unsupported Dev ABI"):
            d.gradle_args(self.root, "armeabi", Path("sdk.aar"))

    def test_missing_platform_pin_fails_before_build_and_removes_stale_receipt(self):
        (self.root / "ci").mkdir()
        (self.root / "ci/plugin-sdk.json").write_text(json.dumps({"release_sha256": {}}))
        directory = self.root / d.STATE
        directory.mkdir(parents=True)
        receipt = directory / "verified-build.json"
        receipt.write_text("{}")
        with patch.dict(os.environ, {}, clear=True), patch.object(d.subprocess, "run") as run:
            with self.assertRaisesRegex(d.DevError, "No reviewed .* plugin SDK hash"):
                d.build(self.root)
        self.assertFalse(receipt.exists())
        run.assert_not_called()

    def test_signing_requires_explicit_persistent_nonproduction_identity(self):
        cert = b"dedicated certificate"
        key = Path(self.temp.name) / "internal.p12"
        key.write_bytes(b"fixture")
        env = dict(zip(d.SIGNING, (
            str(key), "fixture-store", "internal", "fixture-key",
            hashlib.sha256(cert).hexdigest(),
        )))
        with patch.object(d, "command", return_value=cert) as command:
            actual, pin = d.signing_environment(self.root, env)
            self.assertEqual(actual["WEARTAK_DEBUG_KEYSTORE_FILE"], str(key))
            self.assertEqual(pin, hashlib.sha256(cert).hexdigest())
            self.assertIn("-storepass:env", command.call_args.args[0])
            self.assertNotIn("fixture-store", command.call_args.args[0])
        for change in ({"WEARTAK_DEV_CERT_SHA256": d.PRODUCTION_CERT},
                       {"WEARTAK_DEBUG_KEY_ALIAS": "androiddebugkey"},
                       {"WEARTAK_DEBUG_KEY_PASSWORD": ""},
                       {"WEARTAK_DEV_CERT_SHA256": "0" * 64}):
            with patch.object(d, "command", return_value=cert):
                with self.assertRaises(d.DevError):
                    d.signing_environment(self.root, dict(env, **change))

    def test_windows_sdk_pin_is_enforced_with_notices_and_no_linux_fallback(self):
        content = b"reviewed windows SDK fixture"
        pin = dict(commit="a" * 40, overlay=dict(source_sha256="b" * 64),
                   release_sha256=dict(windows=hashlib.sha256(content).hexdigest(),
                                       linux="c" * 64))
        (self.root / "ci").mkdir()
        (self.root / "ci/plugin-sdk.json").write_text(json.dumps(pin))
        checkout = self.root / ".gradle/sdk" / ("a" * 12 + "-" + "b" * 12)
        aar = checkout / "build/outputs/aar/weartak-plugin-sdk-release.aar"
        aar.parent.mkdir(parents=True)
        aar.write_bytes(content)
        for notice in ("LICENSE", "LICENSE-ADDITIONAL-PERMISSION.md"):
            (checkout / notice).write_text("notice")
        with patch.object(d, "os", SimpleNamespace(name="nt")):
            self.assertEqual(d.sdk_inputs(self.root)[1], pin["release_sha256"]["windows"])
            aar.write_bytes(b"tampered or Linux AAR")
            with self.assertRaisesRegex(d.DevError, "reviewed platform hash"):
                d.sdk_inputs(self.root)

    def test_dirty_sync_does_not_fetch_or_contact_github(self):
        with patch.object(d, "git", return_value=" M app/source.kt") as git, \
                patch.object(d.urllib.request, "urlopen") as network:
            with self.assertRaisesRegex(d.DevError, "clean worktree"):
                d.sync(self.root)
        self.assertEqual(git.call_count, 1)
        network.assert_not_called()

    def test_source_snapshot_captures_tracked_uncommitted_and_unmerged_changes(self):
        def git(*args):
            return subprocess.check_output(["git", *args], cwd=self.root, text=True,
                                           stderr=subprocess.PIPE).strip()
        git("init", "--quiet")
        (self.root / "source.txt").write_text("base\n")
        git("add", "source.txt")
        git("-c", "user.name=Dev Lane Test", "-c", "user.email=dev@example.invalid",
            "-c", "commit.gpgsign=false", "commit", "--quiet", "-m", "base")
        base = git("rev-parse", "HEAD")
        (self.root / "source.txt").write_text("unmerged\n")
        git("add", "source.txt")
        git("-c", "user.name=Dev Lane Test", "-c", "user.email=dev@example.invalid",
            "-c", "commit.gpgsign=false", "commit", "--quiet", "-m", "unmerged")
        (self.root / "source.txt").write_text("uncommitted\n")
        head, resolved, source_patch = d.source_snapshot(self.root, base)
        self.assertEqual((head, resolved), (git("rev-parse", "HEAD"), base))
        self.assertIn(b"+uncommitted", source_patch)
        self.assertNotIn(b"+unmerged", source_patch)
        checker = Path(self.temp.name) / "checker"
        subprocess.run(["git", "clone", "--quiet", "--no-checkout", str(self.root), str(checker)],
                       check=True)
        subprocess.run(["git", "checkout", "--quiet", "--detach", base], cwd=checker, check=True)
        subprocess.run(["git", "apply", "--binary", "-"], cwd=checker, input=source_patch, check=True)
        self.assertEqual((checker / "source.txt").read_text(), "uncommitted\n")
        (self.root / "untracked.txt").write_text("untracked\n")
        with self.assertRaisesRegex(d.DevError, "Untracked files"):
            d.source_snapshot(self.root, base)

    def release(self, sha):
        state = dict(project_id="6739", pipeline_iid=1087, source_sha=sha, sha256="d" * 64)
        return dict(tag_name=d.publisher.TAG, draft=False, prerelease=False,
                    target_commitish="develop", published_at="2026-10-25T00:00:00Z",
                    body=f"<!-- {d.publisher.MARKER} {json.dumps(state)} -->")

    def test_sync_fast_forwards_exact_published_canonical_sha_and_records_baseline(self):
        sha = "a" * 40
        network = io.BytesIO(json.dumps(self.release(sha)).encode())
        with patch.object(d.urllib.request, "urlopen", return_value=network), \
                patch.object(d, "ancestry", return_value=True), \
                patch.object(d, "git", side_effect=["", "", "b" * 40, "c" * 40, "", "", sha]) as git, \
                contextlib.redirect_stdout(io.StringIO()):
            d.sync(self.root)
        args = [call.args[1:] for call in git.call_args_list]
        self.assertIn(("fetch", "--no-tags", "--no-recurse-submodules", d.CANONICAL,
                       "refs/heads/main"), args)
        self.assertIn(("-c", "core.hooksPath=" + os.devnull, "merge", "--ff-only", sha), args)
        self.assertEqual(json.loads((self.root / d.STATE / "baseline.json").read_text())["source_sha"], sha)
        self.assertFalse(any("reset" in a or "checkout" in a or "rebase" in a for a in args))

    def test_sync_refuses_unmerged_source_or_divergent_work_without_mutation(self):
        for ancestry in ([False], [True, False]):
            network = io.BytesIO(json.dumps(self.release("a" * 40)).encode())
            with patch.object(d.urllib.request, "urlopen", return_value=network), \
                    patch.object(d, "ancestry", side_effect=ancestry), \
                    patch.object(d, "git", side_effect=["", "", "b" * 40, "c" * 40]) as git:
                with self.assertRaises(d.DevError):
                    d.sync(self.root)
            self.assertFalse(any("merge" in call.args for call in git.call_args_list))
            self.assertFalse((self.root / d.STATE / "baseline.json").exists())

    def test_sync_rejects_draft_release_before_canonical_fetch(self):
        release = self.release("a" * 40)
        release["draft"] = True
        with patch.object(d.urllib.request, "urlopen",
                          return_value=io.BytesIO(json.dumps(release).encode())), \
                patch.object(d, "git", return_value="") as git:
            with self.assertRaisesRegex(d.DevError, "published/stable"):
                d.sync(self.root)
        self.assertEqual(git.call_count, 1)

    def test_sync_requires_prerelease_explicitly_false_before_canonical_fetch(self):
        for value in (True, None, "false", "missing"):
            with self.subTest(prerelease=value):
                release = self.release("a" * 40)
                if value == "missing":
                    release.pop("prerelease")
                else:
                    release["prerelease"] = value
                with patch.object(d.urllib.request, "urlopen",
                                  return_value=io.BytesIO(json.dumps(release).encode())), \
                        patch.object(d, "git", return_value="") as git:
                    with self.assertRaisesRegex(d.DevError, "published/stable"):
                        d.sync(self.root)
                self.assertEqual(git.call_count, 1)

    def test_real_git_sync_uses_published_sha_not_unreleased_main_and_preserves_ahead_work(self):
        upstream = Path(self.temp.name) / "canonical"
        upstream.mkdir()
        def git(root, *args):
            return subprocess.check_output(["git", *args], cwd=root, text=True,
                                           stderr=subprocess.PIPE).strip()
        git(upstream, "init", "--quiet")
        git(upstream, "symbolic-ref", "HEAD", "refs/heads/main")
        shas = []
        for value in ("initial", "release", "unreleased"):
            (upstream / "source.txt").write_text(value)
            git(upstream, "add", "source.txt")
            git(upstream, "-c", "user.name=Dev Lane Test", "-c", "user.email=dev@example.invalid",
                "-c", "commit.gpgsign=false", "commit", "--quiet", "-m", value)
            shas.append(git(upstream, "rev-parse", "HEAD"))
        git(self.root, "clone", "--quiet", "--no-checkout", str(upstream), ".")
        git(self.root, "checkout", "--quiet", "--detach", shas[0])
        (self.root / ".git/info/exclude").write_text(".gradle/\n")
        def network():
            return io.BytesIO(json.dumps(self.release(shas[1])).encode())
        with patch.object(d, "CANONICAL", str(upstream)), \
                patch.object(d.urllib.request, "urlopen", side_effect=lambda *a, **k: network()), \
                contextlib.redirect_stdout(io.StringIO()):
            d.sync(self.root)
            self.assertEqual(git(self.root, "rev-parse", "HEAD"), shas[1])
            git(self.root, "merge", "--quiet", "--ff-only", shas[2])
            with self.assertRaisesRegex(d.DevError, "ahead/diverged"):
                d.sync(self.root)
            self.assertEqual(git(self.root, "rev-parse", "HEAD"), shas[2])
        (self.root / "source.txt").write_text("unfinished feature")
        with patch.object(d.urllib.request, "urlopen") as network_call:
            with self.assertRaisesRegex(d.DevError, "clean worktree"):
                d.sync(self.root)
        network_call.assert_not_called()
        self.assertEqual((self.root / "source.txt").read_text(), "unfinished feature")

    def apk_fixture(self, abi="arm64-v8a"):
        directory = self.root / "app/build/outputs/apk/debug"
        directory.mkdir(parents=True)
        apk = directory / "dev.apk"
        with zipfile.ZipFile(apk, "w") as archive:
            archive.writestr(f"lib/{abi}/libcore.so", b"fixture")
            for name in ("LICENSE", "LICENSE-ADDITIONAL-PERMISSION.md"):
                archive.writestr("assets/licenses/weartak-plugin-sdk/" + name, b"notice")
        metadata = dict(applicationId="com.weartak.wearos.dev", variantName="debug",
                        elements=[dict(outputFile="dev.apk", versionCode=590, versionName="5.9.0",
                                       filters=[dict(filterType="ABI", value=abi)])])
        (directory / "output-metadata.json").write_text(json.dumps(metadata))
        return apk

    def test_apk_verification_checks_actual_package_signer_version_and_hash(self):
        apk = self.apk_fixture()
        signer = "a" * 64
        signature = "Signer #1 certificate SHA-256 digest: " + signer
        badging = ("package: name='com.weartak.wearos.dev' versionCode='590' versionName='5.9.0'\n"
                   "application-debuggable\n")
        with patch.object(d, "command", side_effect=[signature, badging]):
            result = d.verify_apk(self.root, "apksigner", "aapt", signer, "arm64-v8a", {})
        self.assertEqual(result["apk_sha256"], hashlib.sha256(apk.read_bytes()).hexdigest())
        for signatures, manifest in ((signature.replace(signer, d.PRODUCTION_CERT), badging),
                                     (signature, badging.replace(".dev", "")),
                                     (signature, badging.replace("590", "591")),
                                     (signature, badging.replace("application-debuggable", ""))):
            with patch.object(d, "command", side_effect=[signatures, manifest]):
                with self.assertRaises(d.DevError):
                    d.verify_apk(self.root, "apksigner", "aapt", signer, "arm64-v8a", {})

    def test_watch_abi_requires_matching_metadata_and_native_libraries(self):
        signer = "a" * 64
        signature = "Signer #1 certificate SHA-256 digest: " + signer
        badging = ("package: name='com.weartak.wearos.dev' versionCode='590' versionName='5.9.0'\n"
                   "application-debuggable\n")
        apk = self.apk_fixture(abi="armeabi-v7a")
        with patch.object(d, "command", side_effect=[signature, badging]):
            self.assertEqual(d.verify_apk(self.root, "apksigner", "aapt", signer, "armeabi-v7a", {})["abi"],
                             "armeabi-v7a")
        with self.assertRaisesRegex(d.DevError, "Expected single-ABI"):
            d.verify_apk(self.root, "apksigner", "aapt", signer, "arm64-v8a", {})
        with zipfile.ZipFile(apk, "a") as archive:
            archive.writestr("lib/arm64-v8a/libcore.so", b"unexpected second ABI")
        with patch.object(d, "command", side_effect=[signature, badging]):
            with self.assertRaisesRegex(d.DevError, "APK native ABI set"):
                d.verify_apk(self.root, "apksigner", "aapt", signer, "armeabi-v7a", {})

    def test_failed_build_produces_no_verified_receipt(self):
        with patch.dict(os.environ, {}, clear=True), \
                patch.object(d, "sdk_inputs", return_value=(Path("sdk.aar"), "d" * 64)), \
                patch.object(d, "signing_environment", return_value=({}, "a" * 64)), \
                patch.object(d, "android_tools", return_value=("apksigner", "aapt")), \
                patch.object(d.shutil, "which", return_value="java"), \
                patch.object(d, "git", return_value="a" * 40), \
                patch.object(d.subprocess, "run", return_value=type("Result", (), {"returncode": 1})()):
            (self.root / "gradle").mkdir()
            (self.root / "gradle/libs.versions.toml").write_text("")
            with self.assertRaisesRegex(d.DevError, "Dev Gradle build"):
                d.build(self.root)
        self.assertFalse((self.root / d.STATE / "verified-build.json").exists())

    def test_clean_builds_stage_both_abis_and_dirty_rebuild_invalidates_one(self):
        abi = "arm64-v8a"
        apk = self.apk_fixture(abi)
        metadata = apk.with_name("output-metadata.json")
        (self.root / "gradle").mkdir()
        (self.root / "gradle/libs.versions.toml").write_text("")
        def verify(root, signer, aapt, pin, target, env):
            apk.write_bytes(target.encode())
            metadata.write_text(json.dumps({"abi": target}))
            return dict(apk=str(apk), abi=target, apk_sha256=hashlib.sha256(apk.read_bytes()).hexdigest())

        with patch.dict(os.environ, {}, clear=True), \
                patch.object(d, "sdk_inputs", return_value=(Path("sdk.aar"), "d" * 64)), \
                patch.object(d, "signing_environment", return_value=({}, "a" * 64)), \
                patch.object(d, "android_tools", return_value=("apksigner", "aapt")), \
                patch.object(d.shutil, "which", return_value="java"), \
                patch.object(d, "git", side_effect=lambda root, cmd, *args: "a" * 40 if cmd == "rev-parse" else ""), \
                patch.object(d.subprocess, "run", return_value=SimpleNamespace(returncode=0)), \
                patch.object(d, "verify_apk", side_effect=verify), contextlib.redirect_stdout(io.StringIO()):
            for target in d.PUBLISH_ABIS:
                d.build(self.root, abi=target)
            for target in d.PUBLISH_ABIS:
                stage = self.root / d.STATE / target
                receipt = json.loads((stage / "verified-build.json").read_text())
                self.assertEqual(Path(receipt["apk"]).read_bytes(), target.encode())
                self.assertEqual(json.loads((stage / metadata.name).read_text()), {"abi": target})
            with patch.object(d, "git", side_effect=["a" * 40, " M tracked", "a" * 40, ""]):
                d.build(self.root, abi=abi)
        self.assertFalse((self.root / d.STATE / abi / "verified-build.json").exists())
        self.assertTrue((self.root / d.STATE / "x86_64" / "verified-build.json").exists())
        self.assertTrue(json.loads((self.root / d.STATE / "verified-build.json").read_text())["dirty"])

    def test_patch_build_stages_dirty_source_and_rejects_changes_during_build(self):
        abi = "arm64-v8a"
        apk = self.apk_fixture(abi)
        (self.root / "gradle").mkdir()
        (self.root / "gradle/libs.versions.toml").write_text("")
        head, base, content = "a" * 40, "b" * 40, b"tracked patch"
        snapshot = (head, base, content)
        actual = dict(apk=str(apk), abi=abi, apk_sha256=hashlib.sha256(apk.read_bytes()).hexdigest())
        with patch.dict(os.environ, {}, clear=True), \
                patch.object(d, "sdk_inputs", return_value=(Path("sdk.aar"), "d" * 64)), \
                patch.object(d, "signing_environment", return_value=({}, "a" * 64)), \
                patch.object(d, "android_tools", return_value=("apksigner", "aapt")), \
                patch.object(d.shutil, "which", return_value="java"), \
                patch.object(d, "git", side_effect=lambda root, cmd, *args: head if cmd == "rev-parse" else " M source"), \
                patch.object(d.subprocess, "run", return_value=SimpleNamespace(returncode=0)), \
                patch.object(d, "verify_apk", return_value=actual), \
                patch.object(d, "source_snapshot", return_value=snapshot), contextlib.redirect_stdout(io.StringIO()):
            d.build(self.root, abi=abi, source_base=base)
            stage = self.root / d.STATE / abi
            receipt = json.loads((stage / "verified-build.json").read_text())
            self.assertTrue(receipt["dirty"])
            self.assertEqual(receipt["source_base"], base)
            self.assertEqual(receipt["patch_sha256"], hashlib.sha256(content).hexdigest())
            self.assertEqual((stage / "source.patch").read_bytes(), content)
            with patch.object(d, "source_snapshot", side_effect=[snapshot, (head, base, b"changed")]), \
                    self.assertRaisesRegex(d.DevError, "Source changed during Dev build"):
                d.build(self.root, abi=abi, source_base=base)
            self.assertFalse((stage / "verified-build.json").exists())


if __name__ == "__main__":
    unittest.main()
