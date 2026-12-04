import copy
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import urllib.parse

from ci import publish_dev_release as p


def state(build="20261203T202846000001Z"):
    return dict(build_id=build, source_sha="a" * 40, package="com.weartak.wearos.dev",
                version_name="5.9.0", version_code=590, signer_sha256="b" * 64,
                apk_sha256=hashlib.sha256(b"dev apk").hexdigest(), sdk_sha256="c" * 64)


def asset(number, build):
    name = f"WearTAK-Dev-5.9.0-b{build}-g{'a' * 12}.apk"
    return dict(id=number, name=name, label=name, size=7, state="uploaded")


class DevGitHub:
    def __init__(self, previous=None):
        self.calls = []
        self.items = []
        self.release = None
        self.mirrored = True
        self.tag = True
        self.bad_digest = False
        self.content = {}
        self.stable = dict(id=423507202, name="Latest Release (5.9.0-p1087)",
                           assets=[dict(id=828233394, name="WearTAK-5.9.0-p1087.apk")])
        if previous:
            self.release = dict(id=2, tag_name=p.TAG, draft=False, prerelease=True,
                                name="Latest Dev", body=p.body_for(previous))

    def request(self, method, path, data=None, **kwargs):
        self.calls.append((method, path, data))
        if method == "GET" and path == "":
            return dict(full_name=p.production.PERSONAL_REPO, private=False, disabled=False, archived=False)
        if method == "GET" and path.startswith("commits/"):
            return dict(sha=path.split("/")[1]) if self.mirrored else None
        if path == f"git/ref/tags/{p.TAG}":
            return dict(ref=f"refs/tags/{p.TAG}") if self.tag else None
        if path == f"releases/tags/{p.TAG}":
            return copy.deepcopy(self.release)
        if method == "POST" and path == "releases":
            assert data["tag_name"] == p.TAG
            self.release = dict(data, id=2)
            return copy.deepcopy(self.release)
        if method == "POST" and path.startswith("releases/2/assets?"):
            query = urllib.parse.parse_qs(urllib.parse.urlsplit(path).query)
            item = dict(id=100, name=query["name"][0], label=query["label"][0],
                        size=len(data), state="uploaded")
            self.items.append(item)
            self.content[100] = data
            return copy.deepcopy(item)
        if path == "releases/2":
            if method == "PATCH":
                self.release.update(data)
            return copy.deepcopy(self.release)
        if method == "DELETE" and path.startswith("releases/assets/"):
            number = int(path.rsplit("/", 1)[1])
            assert number != 828233394
            self.items = [a for a in self.items if a["id"] != number]
            return None
        raise AssertionError(f"Unexpected API operation: {method} {path}")

    def assets(self, number):
        assert number == 2
        return copy.deepcopy(self.items)

    def download_digest(self, number):
        self.calls.append(("DOWNLOAD", str(number), None))
        content = self.content[number]
        return len(content), "bad" if self.bad_digest else hashlib.sha256(content).hexdigest()


class DevPublisherTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        (self.root / p.dev.STATE).mkdir(parents=True)

    def publish(self, api, current=None):
        with patch.object(p, "verified_local", return_value=(current or state(), b"dev apk")), \
                patch("builtins.print"):
            p.publish(api, self.root, {})

    def test_channel_is_separate_prerelease_and_never_takes_native_latest(self):
        api = DevGitHub()
        before = copy.deepcopy(api.stable)
        self.publish(api)
        self.assertTrue(api.release["name"].startswith("Latest Dev (5.9.0-"))
        self.assertTrue(api.release["prerelease"])
        self.assertFalse(api.release["draft"])
        self.assertEqual(api.release["make_latest"], "false")
        self.assertNotEqual(p.TAG, p.production.TAG)
        self.assertEqual(api.stable, before)
        self.assertEqual(len(api.items), 1)
        methods = [c[0] for c in api.calls]
        self.assertLess(methods.index("DOWNLOAD"), methods.index("PATCH"))
        receipt = json.loads((self.root / p.dev.STATE / "published-dev.json").read_text())
        self.assertEqual(receipt["source_sha"], state()["source_sha"])
        self.assertEqual(receipt["build_id"], state()["build_id"])
        self.assertEqual(receipt["tag"], p.TAG)

    def test_absent_public_corresponding_source_or_tag_never_writes(self):
        for field in ("mirrored", "tag"):
            api = DevGitHub()
            setattr(api, field, False)
            with self.assertRaises(p.dev.DevError):
                self.publish(api)
            self.assertTrue(all(c[0] == "GET" for c in api.calls))
            self.assertIsNone(api.release)

    def test_invalid_local_artifact_never_creates_placeholder_or_contacts_api(self):
        api = DevGitHub()
        with patch.object(p, "verified_local", side_effect=p.dev.DevError("not verified")):
            with self.assertRaisesRegex(p.dev.DevError, "not verified"):
                p.publish(api, self.root, {})
        self.assertEqual(api.calls, [])
        self.assertIsNone(api.release)

    def test_retention_keeps_newer_unowned_and_production_assets(self):
        old = "20261202T202846000001Z"
        api = DevGitHub(state(old))
        api.release["body"] = "Operator notes\n" + api.release["body"] + "\nKeep these notes."
        api.items = [asset(2, old), asset(3, "20261204T202846000001Z"),
                     dict(asset(4, old), label="human"),
                     dict(id=5, name="WearTAK-5.9.0-p1087.apk", label=None)]
        self.publish(api)
        self.assertEqual({a["id"] for a in api.items}, {3, 4, 5, 100})
        methods = [c[0] for c in api.calls]
        self.assertLess(methods.index("DOWNLOAD"), methods.index("DELETE"))
        self.assertLess(methods.index("PATCH"), methods.index("DELETE"))
        self.assertTrue(api.release["body"].startswith("Operator notes\n"))
        self.assertTrue(api.release["body"].endswith("\nKeep these notes."))

    def test_older_completed_build_never_replaces_newer_dev_publication(self):
        api = DevGitHub(state("20261204T202846000001Z"))
        before = copy.deepcopy(api.release)
        self.publish(api)
        self.assertEqual(api.release, before)
        self.assertTrue(all(c[0] == "GET" for c in api.calls))

    def test_bad_upload_retains_previous_dev_and_never_sets_ready_or_prunes(self):
        api = DevGitHub(state("20261202T202846000001Z"))
        api.items = [asset(2, "20261202T202846000001Z")]
        before = copy.deepcopy(api.release)
        api.bad_digest = True
        with self.assertRaisesRegex(p.dev.DevError, "verification"):
            self.publish(api)
        self.assertEqual(api.release, before)
        self.assertIn(2, {a["id"] for a in api.items})
        self.assertFalse(any(c[0] in ("PATCH", "DELETE") for c in api.calls))

    def test_retry_reuses_verified_asset_without_reupload(self):
        api = DevGitHub()
        self.publish(api)
        api.calls.clear()
        self.publish(api)
        self.assertFalse(any(c[0] in ("POST", "DELETE") for c in api.calls))
        self.assertEqual(len(api.items), 1)

    def test_production_release_at_dev_tag_is_never_modified(self):
        api = DevGitHub(state())
        api.release["tag_name"] = p.production.TAG
        api.release["prerelease"] = False
        with self.assertRaisesRegex(p.dev.DevError, "unowned"):
            self.publish(api)
        self.assertFalse(any(c[0] in ("POST", "PATCH", "DELETE") for c in api.calls))

    def test_dirty_local_receipt_is_not_publicly_publishable(self):
        receipt = dict(state(), dirty=True, abi="arm64-v8a")
        (self.root / p.dev.STATE / "verified-build.json").write_text(json.dumps(receipt))
        with self.assertRaisesRegex(p.dev.DevError, "clean, unchanged"):
            p.verified_local(self.root, {})

    def test_reverified_local_package_signature_and_hash_must_match_receipt(self):
        apk = self.root / "fixture.apk"
        apk.write_bytes(b"dev apk")
        actual = dict(apk=str(apk), package="com.weartak.wearos.dev", version_code=590,
                      version_name="5.9.0", abi="armeabi-v7a", signer_sha256="b" * 64,
                      apk_sha256=hashlib.sha256(b"dev apk").hexdigest(), bytes=7)
        receipt = dict(state(), **actual, dirty=False)
        (self.root / p.dev.STATE / "verified-build.json").write_text(json.dumps(receipt))
        for change in ({}, {"package": "com.weartak.wearos"}, {"signer_sha256": p.dev.PRODUCTION_CERT},
                       {"abi": "arm64-v8a"}):
            with patch.object(p.dev, "git", side_effect=["", state()["source_sha"]]), \
                    patch.object(p.dev, "sdk_inputs", return_value=(Path("sdk.aar"), "c" * 64)), \
                    patch.object(p.dev, "signing_environment", return_value=({}, "b" * 64)), \
                    patch.object(p.dev, "android_tools", return_value=("apksigner", "aapt")), \
                    patch.object(p.dev, "verify_apk", return_value=dict(actual, **change)) as verify:
                if change:
                    with self.assertRaisesRegex(p.dev.DevError, "differs from verified"):
                        p.verified_local(self.root, {})
                else:
                    result, contents = p.verified_local(self.root, {})
                    self.assertEqual(result["source_sha"], state()["source_sha"])
                    self.assertEqual(contents, b"dev apk")
                verify.assert_called_once_with(self.root, "apksigner", "aapt", "b" * 64, "armeabi-v7a", {})

    def test_unsupported_receipt_abi_is_rejected_before_apk_verification(self):
        receipt = dict(state(), dirty=False, abi="armeabi")
        (self.root / p.dev.STATE / "verified-build.json").write_text(json.dumps(receipt))
        with patch.object(p.dev, "git", side_effect=["", receipt["source_sha"]]), \
                patch.object(p.dev, "verify_apk") as verify:
            with self.assertRaisesRegex(p.dev.DevError, "Invalid Dev ABI"):
                p.verified_local(self.root, {})
        verify.assert_not_called()


if __name__ == "__main__":
    unittest.main()
