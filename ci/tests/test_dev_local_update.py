import base64
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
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
        self.assertEqual(set(artifacts), {"catalog-universal", "emulator"})
        self.assertEqual(artifacts["catalog-universal"][2], ["armeabi-v7a", "x86_64"])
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

    def test_output_binds_roles_and_remains_separate_from_existing_publisher(self):
        class Result:
            returncode = 0
        sha = "a" * 40
        signed = {"catalog-universal": (self.directory / "universal.apk", "universal",
                                        ["armeabi-v7a", "x86_64"], update.digest(self.directory / "universal.apk")),
                  "emulator": (self.directory / "x86_64.apk", "x86_64",
                               ["x86_64"], update.digest(self.directory / "x86_64.apk"))}
        cert_file = self.root / "cert.der"
        cert_file.write_bytes(b"fixture")
        with patch.object(update, "source", return_value=sha), \
             patch.object(update.wear_version, "read_manifest", return_value=("5.9.0", 590)), \
             patch.object(update, "toolchain", return_value=("8.14.5", "8.13.2")), \
             patch.object(dev_lane, "sdk_inputs", return_value=(Path("sdk.aar"), "d" * 64)), \
             patch.object(dev_lane, "signing_environment", return_value=({}, self.cert)), \
             patch.object(update, "digest", side_effect=lambda path: self.cert if path == self.root / update.CERT
                          else hashlib.sha256(path.read_bytes()).hexdigest()), \
             patch.object(update, "provenance_environment", return_value=({}, cert_file)), \
             patch.object(dev_lane, "android_tools", return_value=("apksigner", "aapt")), \
             patch.object(update.shutil, "which", return_value="java"), \
             patch.object(update.subprocess, "run", return_value=Result()) as run, \
             patch.object(update, "verify_outputs", return_value=signed), \
             patch.object(dev_lane, "command", return_value=b"signature"):
            update.build(self.root, self.output, 591, 590, {})
        self.assertIn("-PweartakLocalDevUpdate=true", run.call_args.args[0])
        self.assertEqual([path.name for path in self.output.glob("*.json")], ["provenance.json"])
        envelope = json.loads((self.output / "provenance.json").read_text())
        self.assertEqual(list(envelope), ["payload", "signature"])
        payload = json.loads(base64.b64decode(envelope["payload"]))
        self.assertEqual(list(payload), [
            "repository", "sourceCommit", "releaseTag", "buildVariant", "buildTimestamp",
            "gradleVersion", "androidGradlePluginVersion", "packageName", "versionName",
            "versionCode", "signerSha256", "apks",
        ])
        self.assertEqual(payload["sourceCommit"], sha)
        self.assertEqual(payload["versionCode"], 591)
        self.assertEqual({item["role"] for item in payload["apks"]}, {"catalog-universal", "emulator"})
        for item in payload["apks"]:
            self.assertEqual(list(item), ["role", "filename", "sha256", "abis"])
            self.assertEqual(item["abis"], sorted(item["abis"]))
            self.assertTrue(item["filename"].startswith("WearTAK-Dev-5.9.0-vc591-gaaaaaaaaaaaa-"))
            self.assertEqual(update.digest(self.output / item["filename"]), item["sha256"])
        self.assertFalse((self.root / dev_lane.STATE / "verified-build.json").exists())

    def test_provenance_key_must_be_separate_and_outside_checkout(self):
        cert = self.root / "cert.der"
        cert.write_bytes(b"public")
        key = self.root / "key.p12"
        key.write_bytes(b"private")
        pin = hashlib.sha256(cert.read_bytes()).hexdigest()
        env = dict(zip(update.PROVENANCE_ENV, (str(key), "pass", "alias", "pass", str(cert), pin)))
        for apk_cert in (pin, "a" * 64):
            with self.assertRaisesRegex(dev_lane.DevError, "provenance"):
                update.provenance_environment(self.root, env, apk_cert)

    @unittest.skipUnless(shutil.which("java") and shutil.which("keytool"), "JDK required")
    def test_real_provenance_signature_and_same_key_rejection(self):
        keystore = self.root / "fixture.p12"
        cert = self.root / "fixture.der"
        payload = self.root / "payload"
        payload.write_bytes(b'{"repository":"aegorsuch/weartak-wearos"}')
        env = dict(os.environ, WEARTAK_PROVENANCE_STORE_PASSWORD="fixturepass",
                   WEARTAK_PROVENANCE_KEY_PASSWORD="fixturepass",
                   WEARTAK_PROVENANCE_KEYSTORE_FILE=str(keystore),
                   WEARTAK_PROVENANCE_KEY_ALIAS="fixture", WEARTAK_DEV_CERT_SHA256="a" * 64)
        subprocess.run(["keytool", "-genkeypair", "-keystore", str(keystore),
                        "-storetype", "PKCS12", "-storepass:env", "WEARTAK_PROVENANCE_STORE_PASSWORD",
                        "-keypass:env", "WEARTAK_PROVENANCE_KEY_PASSWORD", "-alias", "fixture",
                        "-keyalg", "RSA", "-keysize", "3072", "-validity", "1",
                        "-dname", "CN=Fixture"], env=env, check=True, capture_output=True)
        exported = subprocess.run(["keytool", "-exportcert", "-keystore", str(keystore),
                                   "-storepass:env", "WEARTAK_PROVENANCE_STORE_PASSWORD",
                                   "-alias", "fixture"], env=env, check=True, capture_output=True)
        cert.write_bytes(exported.stdout)
        env["WEARTAK_PROVENANCE_CERT_SHA256"] = hashlib.sha256(exported.stdout).hexdigest()
        signer = update.ROOT / "ci/SignDevProvenance.java"
        apk_cert = update.ROOT / update.CERT
        signature = subprocess.run(["java", str(signer), str(payload), str(cert), str(apk_cert)],
                                   env=env, check=True, capture_output=True).stdout
        self.assertEqual(len(signature), 384)
        if shutil.which("openssl"):
            public = self.root / "public.pem"
            signed_payload = self.root / "domain-payload"
            signed_payload.write_bytes(b"WEARTAK-DEV-PROVENANCE\0" + payload.read_bytes())
            signature_file = self.root / "signature"
            signature_file.write_bytes(signature)
            public.write_bytes(subprocess.run(
                ["openssl", "x509", "-inform", "DER", "-in", str(cert), "-pubkey", "-noout"],
                check=True, capture_output=True).stdout)
            verified = subprocess.run(
                ["openssl", "dgst", "-sha256", "-verify", str(public),
                 "-signature", str(signature_file), str(signed_payload)], capture_output=True)
            self.assertEqual(verified.returncode, 0)
            signed_payload.write_bytes(b"WEARTAK-DEV-PROVENANCE-V3\0" + payload.read_bytes())
            self.assertNotEqual(subprocess.run(
                ["openssl", "dgst", "-sha256", "-verify", str(public),
                 "-signature", str(signature_file), str(signed_payload)], capture_output=True).returncode, 0)
        rejected = subprocess.run(["java", str(signer), str(payload), str(cert), str(cert)],
                                  env=env, capture_output=True)
        self.assertNotEqual(rejected.returncode, 0)
        env["WEARTAK_PROVENANCE_CERT_SHA256"] = "0" * 64
        rejected = subprocess.run(["java", str(signer), str(payload), str(cert), str(apk_cert)],
                                  env=env, capture_output=True)
        self.assertNotEqual(rejected.returncode, 0)


if __name__ == "__main__":
    unittest.main()
