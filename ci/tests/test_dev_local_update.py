import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

from ci import dev_lane, dev_local_update as update


class LocalUpdateTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "work"
        self.root.mkdir()
        self.output = Path(self.temp.name) / "output"
        self.directory = self.root / "app/build/outputs/apk/debug"
        self.directory.mkdir(parents=True)
        self.cert = "a" * 64
        self.make_outputs()

    def make_outputs(self, universal=("armeabi-v7a", "x86_64"), emulator=("x86_64",)):
        entries = []
        for suffix, abis, filters in (
            ("universal", universal, []),
            ("armeabi-v7a", ("armeabi-v7a",), [{"filterType": "ABI", "value": "armeabi-v7a"}]),
            ("x86_64", emulator, [{"filterType": "ABI", "value": "x86_64"}]),
        ):
            filename = suffix + ".apk"
            with zipfile.ZipFile(self.directory / filename, "w") as archive:
                for abi in abis:
                    archive.writestr(f"lib/{abi}/libcore.so", abi.encode())
                for notice in ("LICENSE", "LICENSE-ADDITIONAL-PERMISSION.md"):
                    archive.writestr(f"assets/licenses/weartak-plugin-sdk/{notice}", b"notice")
            entries.append(dict(outputFile=filename, versionCode=591, versionName="5.9.0", filters=filters))
        metadata = dict(applicationId="com.weartak.wearos.dev", variantName="debug", elements=entries)
        (self.directory / "output-metadata.json").write_text(json.dumps(metadata))

    def command(self, args, *unused, **kwargs):
        if args[1] == "verify":
            return "Signer #1 certificate SHA-256 digest: " + self.cert
        if args[1:3] == ["dump", "badging"]:
            return ("package: name='com.weartak.wearos.dev' versionCode='591' versionName='5.9.0'\n"
                    "application-debuggable\n")
        raise AssertionError(args)

    def verify(self):
        return update.verify_outputs(self.root, "aapt", "apksigner", self.cert, 591, "5.9.0", {})

    def test_pair_verifies_exact_abis_and_matching_native_payload(self):
        with patch.object(dev_lane, "command", side_effect=self.command):
            artifacts = self.verify()
        self.assertEqual(set(artifacts), {"catalog-universal", "watch", "emulator"})
        self.assertEqual(artifacts["catalog-universal"][2], ["armeabi-v7a", "x86_64"])
        self.assertEqual(artifacts["watch"][2], ["armeabi-v7a"])
        self.assertEqual(artifacts["emulator"][2], ["x86_64"])

    def test_missing_extra_or_inconsistent_abi_fails(self):
        for universal, emulator in (
            (("armeabi-v7a",), ("x86_64",)),
            (("armeabi-v7a", "x86_64", "arm64-v8a"), ("x86_64",)),
            (("armeabi-v7a", "x86_64"), ("x86_64", "arm64-v8a")),
        ):
            with self.subTest(universal=universal, emulator=emulator):
                self.make_outputs(universal, emulator)
                with patch.object(dev_lane, "command", side_effect=self.command):
                    with self.assertRaisesRegex(dev_lane.DevError, "ABI set"):
                        self.verify()
        self.make_outputs()
        with zipfile.ZipFile(self.directory / "x86_64.apk", "a") as archive:
            archive.writestr("lib/x86_64/libother.so", b"unexpected")
        with patch.object(dev_lane, "command", side_effect=self.command):
            with self.assertRaisesRegex(dev_lane.DevError, "native libraries"):
                self.verify()
        self.make_outputs()
        with zipfile.ZipFile(self.directory / "armeabi-v7a.apk", "a") as archive:
            archive.writestr("lib/armeabi-v7a/libother.so", b"unexpected")
        with patch.object(dev_lane, "command", side_effect=self.command):
            with self.assertRaisesRegex(dev_lane.DevError, "native libraries"):
                self.verify()

    def test_rejects_bad_signer_version_size_and_duplicate_metadata(self):
        with patch.object(dev_lane, "command", return_value="Signer #1 certificate SHA-256 digest: " + "b" * 64):
            with self.assertRaisesRegex(dev_lane.DevError, "signer"):
                self.verify()
        with patch.object(dev_lane, "command", side_effect=self.command), patch.object(update, "MAX_APK", 1):
            with self.assertRaisesRegex(dev_lane.DevError, "size"):
                self.verify()
        metadata_path = self.directory / "output-metadata.json"
        metadata = json.loads(metadata_path.read_text())
        metadata["elements"][0]["versionCode"] = 590
        metadata_path.write_text(json.dumps(metadata))
        with self.assertRaisesRegex(dev_lane.DevError, "versions"):
            self.verify()
        metadata["elements"][0]["versionCode"] = 591
        metadata["elements"][0]["filters"] = metadata["elements"][2]["filters"]
        metadata_path.write_text(json.dumps(metadata))
        with self.assertRaisesRegex(dev_lane.DevError, "filters"):
            self.verify()

    def test_version_floor_and_ci_fail_before_build(self):
        with patch.object(update.subprocess, "run") as run:
            for code, floor, env in ((590, 590, {}), (591, 590, {"CI_PIPELINE_ID": "1"})):
                with self.assertRaises(dev_lane.DevError):
                    update.build(self.root, self.output, code, floor, env)
            run.assert_not_called()
        self.assertFalse(self.output.exists())

    def test_output_contains_only_verified_versioned_apks(self):
        class Result:
            returncode = 0
        sha = "a" * 40
        signed = {"catalog-universal": (self.directory / "universal.apk", "universal",
                                        ["armeabi-v7a", "x86_64"], update.digest(self.directory / "universal.apk")),
                  "watch": (self.directory / "armeabi-v7a.apk", "Watch-armeabi-v7a",
                            ["armeabi-v7a"], update.digest(self.directory / "armeabi-v7a.apk")),
                  "emulator": (self.directory / "x86_64.apk", "Emulator-x86_64",
                               ["x86_64"], update.digest(self.directory / "x86_64.apk"))}
        with patch.object(update, "source", return_value=sha), \
             patch.object(update.wear_version, "read_manifest", return_value=("5.9.0", 590)), \
             patch.object(dev_lane, "sdk_inputs", return_value=(Path("sdk.aar"), "d" * 64)), \
             patch.object(dev_lane, "signing_environment", return_value=({}, self.cert)), \
             patch.object(update, "digest", side_effect=lambda path: self.cert if path == self.root / update.CERT
                          else hashlib.sha256(path.read_bytes()).hexdigest()), \
             patch.object(dev_lane, "android_tools", return_value=("apksigner", "aapt")), \
             patch.object(update.shutil, "which", return_value="java"), \
             patch.object(update.subprocess, "run", return_value=Result()) as run, \
             patch.object(update, "verify_outputs", return_value=signed):
            update.build(self.root, self.output, 591, 590, {})
        self.assertIn("-PweartakLocalDevUpdate=true", run.call_args.args[0])
        self.assertEqual({path.name for path in self.output.iterdir()}, {
            "WearTAK-Dev-5.9.0-vc591-gaaaaaaaaaaaa-universal.apk",
            "WearTAK-Dev-5.9.0-vc591-gaaaaaaaaaaaa-Watch-armeabi-v7a.apk",
            "WearTAK-Dev-5.9.0-vc591-gaaaaaaaaaaaa-Emulator-x86_64.apk",
        })
        for apk, suffix, _, expected_hash in signed.values():
            path = self.output / f"WearTAK-Dev-5.9.0-vc591-gaaaaaaaaaaaa-{suffix}.apk"
            self.assertEqual(update.digest(path), expected_hash)
        self.assertFalse((self.root / dev_lane.STATE / "verified-build.json").exists())


if __name__ == "__main__":
    unittest.main()
