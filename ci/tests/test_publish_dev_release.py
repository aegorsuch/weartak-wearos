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


def pair():
    current = state()
    current.pop("apk_sha256")
    contents = {abi: f"dev apk {abi}".encode() for abi in p.dev.PUBLISH_ABIS}
    current["apks"] = {abi: dict(build_id=current["build_id"], apk_sha256=hashlib.sha256(data).hexdigest())
                       for abi, data in contents.items()}
    return current, contents


class DevGitHub:
    def __init__(self, previous=None):
        self.calls = []
        self.items = []
        self.release = None
        self.mirrored = True
        self.main_sha = "a" * 40
        self.tag = True
        self.bad_digest = False
        self.content = {}
        self.stable = dict(id=423507202, name="Latest TAK.gov Forge Pipeline Release (5.9.0-p1087)",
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
        if method == "GET" and path == "git/ref/heads/main":
            return dict(object=dict(sha=self.main_sha))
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
            number = 100 + len(self.content)
            item = dict(id=number, name=query["name"][0], label=query["label"][0],
                        size=len(data), state="uploaded")
            self.items.append(item)
            self.content[number] = data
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
        return len(content), "bad" if self.bad_digest == number else hashlib.sha256(content).hexdigest()


class DevPublisherTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        (self.root / p.dev.STATE).mkdir(parents=True)

    def publish(self, api, current=None):
        state_and_contents = pair()
        if current:
            state_and_contents[0].update(current)
        with patch.object(p, "verified_local", return_value=state_and_contents), \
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
        self.assertEqual(len(api.items), 3)
        methods = [c[0] for c in api.calls]
        self.assertLess(methods.index("DOWNLOAD"), methods.index("PATCH"))
        receipt = json.loads((self.root / p.dev.STATE / "published-dev.json").read_text())
        self.assertEqual(receipt["source_sha"], state()["source_sha"])
        self.assertEqual(receipt["build_id"], state()["build_id"])
        self.assertEqual(receipt["tag"], p.TAG)
        self.assertEqual(set(receipt["assets"]), set(p.dev.PUBLISH_ABIS))
        self.assertEqual(methods[:methods.index("PATCH")].count("DOWNLOAD"), 3)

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

    def test_dev_does_not_require_current_main(self):
        api = DevGitHub()
        api.main_sha = "d" * 40
        self.publish(api)
        self.assertFalse(any(call[1] == "git/ref/heads/main" for call in api.calls))
        self.assertFalse(api.release["draft"])

    def test_changed_source_during_upload_prevents_release_update(self):
        api = DevGitHub(state("20261202T202846000001Z"))
        original = pair()
        changed = (dict(original[0], source_sha="d" * 40), original[1])
        with patch.object(p, "verified_local", side_effect=[original, changed]), \
                self.assertRaisesRegex(p.dev.DevError, "changed during upload"):
            p.publish(api, self.root, {})
        self.assertFalse(any(call[0] in ("PATCH", "DELETE") for call in api.calls))

    def test_retention_keeps_newer_unowned_and_production_assets(self):
        old = "20261202T202846000001Z"
        api = DevGitHub(state(old))
        api.release["body"] = "Operator notes\n" + api.release["body"] + "\nKeep these notes."
        api.items = [asset(2, old), asset(3, "20261204T202846000001Z"),
                     dict(asset(4, old), label="human"),
                     dict(id=5, name="WearTAK-5.9.0-p1087.apk", label=None)]
        self.publish(api)
        self.assertEqual({a["id"] for a in api.items}, {3, 4, 5, 100, 101, 102})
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
        api.bad_digest = 102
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
        self.assertEqual(len(api.items), 3)

    def test_production_release_at_dev_tag_is_never_modified(self):
        api = DevGitHub(state())
        api.release["tag_name"] = p.production.TAG
        api.release["prerelease"] = False
        with self.assertRaisesRegex(p.dev.DevError, "unowned"):
            self.publish(api)
        self.assertFalse(any(c[0] in ("POST", "PATCH", "DELETE") for c in api.calls))

    def test_dirty_local_receipt_without_patch_is_not_publicly_publishable(self):
        current, _, _ = self.staging()
        with patch.object(p.dev, "git", side_effect=[current["source_sha"], " M tracked"]), \
                self.assertRaisesRegex(p.dev.DevError, "verified source patch"):
            p.verified_local(self.root, {})

    def staging(self):
        current, payloads = pair()
        actuals = []
        for abi, data in payloads.items():
            directory = self.root / p.dev.STATE / abi
            directory.mkdir(exist_ok=True)
            apk = directory / "fixture.apk"
            apk.write_bytes(data)
            actual = dict(apk=str(apk), abi=abi, apk_sha256=hashlib.sha256(data).hexdigest(),
                          bytes=len(data), **{key: current[key] for key in
                                              ("package", "version_name", "version_code", "signer_sha256")})
            receipt = dict(actual, dirty=False, **{key: current[key] for key in
                                                   ("source_sha", "sdk_sha256", "build_id")})
            (directory / "verified-build.json").write_text(json.dumps(receipt))
            actuals.append(actual)
        return current, payloads, actuals

    def test_reverification_requires_both_untampered_apks(self):
        current, payloads, actuals = self.staging()
        for change in ({}, {"package": "com.weartak.wearos"}, {"signer_sha256": p.dev.PRODUCTION_CERT},
                       {"abi": "arm64-v8a"}):
            with patch.object(p.dev, "git", side_effect=[current["source_sha"], "", current["source_sha"], ""]), \
                    patch.object(p.dev, "sdk_inputs", return_value=(Path("sdk.aar"), "c" * 64)), \
                    patch.object(p.dev, "signing_environment", return_value=({}, "b" * 64)), \
                    patch.object(p.dev, "android_tools", return_value=("apksigner", "aapt")), \
                    patch.object(p.dev, "verify_apk", side_effect=[actuals[0], actuals[1], dict(actuals[2], **change)]):
                if change:
                    with self.assertRaisesRegex(p.dev.DevError, "differs from verified"):
                        p.verified_local(self.root, {})
                else:
                    self.assertEqual(p.verified_local(self.root, {}), (current, payloads))

    def test_missing_or_different_source_second_abi_fails_before_verification(self):
        current, _, _ = self.staging()
        path = self.root / p.dev.STATE / "x86_64" / "verified-build.json"
        receipt = json.loads(path.read_text())
        path.unlink()
        with patch.object(p.dev, "git", return_value=current["source_sha"]), \
                patch.object(p.dev, "verify_apk") as verify:
            with self.assertRaisesRegex(p.dev.DevError, "Missing verified Dev receipt for x86_64"):
                p.verified_local(self.root, {})
        receipt["source_sha"] = "d" * 40
        path.write_text(json.dumps(receipt))
        with patch.object(p.dev, "git", return_value=current["source_sha"]):
            with self.assertRaisesRegex(p.dev.DevError, "same unchanged source"):
                p.verified_local(self.root, {})
        verify.assert_not_called()

    def test_patch_receipts_require_identical_current_source_for_all_abis(self):
        current, payloads, actuals = self.staging()
        base, content = "d" * 40, b"example source patch"
        digest = hashlib.sha256(content).hexdigest()
        for abi in p.dev.PUBLISH_ABIS:
            directory = self.root / p.dev.STATE / abi
            path = directory / "verified-build.json"
            receipt = json.loads(path.read_text())
            receipt.update(dirty=True, source_base=base, patch_sha256=digest)
            path.write_text(json.dumps(receipt))
            (directory / "source.patch").write_bytes(content)
        snapshot = (current["source_sha"], base, content)
        def verify():
            with patch.object(p.dev, "git", return_value=current["source_sha"]), \
                    patch.object(p.dev, "source_snapshot", return_value=snapshot), \
                    patch.object(p.dev, "sdk_inputs", return_value=(Path("sdk.aar"), "c" * 64)), \
                    patch.object(p.dev, "signing_environment", return_value=({}, "b" * 64)), \
                    patch.object(p.dev, "android_tools", return_value=("apksigner", "aapt")), \
                    patch.object(p.dev, "verify_apk", side_effect=actuals):
                return p.verified_local(self.root, {})
        result, contents = verify()
        self.assertEqual(result["source_sha"], base)
        self.assertEqual(result["patch_sha256"], digest)
        self.assertEqual(contents, dict(payloads, **{"source.patch": content}))
        (self.root / p.dev.STATE / "x86_64" / "source.patch").write_bytes(b"tampered")
        with self.assertRaisesRegex(p.dev.DevError, "same unchanged source patch"):
            verify()

    def test_source_patch_is_verified_before_release_update_and_previous_pruning(self):
        current, contents = pair()
        contents["source.patch"] = b"example patch"
        current["patch_sha256"] = hashlib.sha256(contents["source.patch"]).hexdigest()
        api = DevGitHub(state("20261202T202846000001Z"))
        api.items = [asset(2, "20261202T202846000001Z")]
        with patch.object(p, "verified_local", return_value=(current, contents)):
            p.publish(api, self.root, {})
        self.assertIn("source.patch", api.release["body"])
        self.assertEqual(len([c for c in api.calls if c[0] == "DOWNLOAD"]), 4)
        self.assertTrue(any(a["name"].endswith("-source.patch") for a in api.items))
        methods = [c[0] for c in api.calls]
        self.assertLess(methods.index("PATCH"), methods.index("DELETE"))
        self.assertEqual(p.state_from(api.release), current)

    def test_bad_source_patch_upload_preserves_previous_release(self):
        current, contents = pair()
        contents["source.patch"] = b"example patch"
        current["patch_sha256"] = hashlib.sha256(contents["source.patch"]).hexdigest()
        api = DevGitHub(state("20261202T202846000001Z"))
        api.items = [asset(2, "20261202T202846000001Z")]
        api.bad_digest = 100
        before = copy.deepcopy(api.release)
        with patch.object(p, "verified_local", return_value=(current, contents)), \
                self.assertRaisesRegex(p.dev.DevError, "verification"):
            p.publish(api, self.root, {})
        self.assertEqual(api.release, before)
        self.assertFalse(any(c[0] in ("PATCH", "DELETE") for c in api.calls))

    def test_previous_source_patch_is_retained_until_verified_replacement(self):
        previous, _ = pair()
        previous["build_id"] = "20261202T202846000001Z"
        for item in previous["apks"].values():
            item["build_id"] = previous["build_id"]
        previous["patch_sha256"] = hashlib.sha256(b"old patch").hexdigest()
        prefix = f"WearTAK-Dev-5.9.0-b{previous['build_id']}-g{'a' * 12}"
        old_patch = dict(id=10, name=f"{prefix}-source.patch", label=f"{prefix}-source.patch",
                         size=9, state="uploaded")
        current, contents = pair()
        contents["source.patch"] = b"new patch"
        current["patch_sha256"] = hashlib.sha256(contents["source.patch"]).hexdigest()
        api = DevGitHub(previous)
        api.items = [old_patch]
        with patch.object(p, "verified_local", return_value=(current, contents)), patch("builtins.print"):
            p.publish(api, self.root, {})
        self.assertNotIn(old_patch["id"], {item["id"] for item in api.items})
        self.assertTrue(any(item["name"].endswith("-source.patch") for item in api.items))
        methods = [call[0] for call in api.calls]
        self.assertLess(methods.index("PATCH"), methods.index("DELETE"))
        self.assertEqual(methods[:methods.index("PATCH")].count("DOWNLOAD"), 4)

    def test_replacement_refuses_incompatible_signer_or_version(self):
        for changes in (dict(signer_sha256="1" * 64), dict(version_code=591)):
            api = DevGitHub(dict(state("20261202T202846000001Z"), **changes))
            with self.assertRaisesRegex(p.dev.DevError, "change signer or downgrade"):
                self.publish(api)
            self.assertTrue(all(c[0] == "GET" for c in api.calls))

    def test_existing_two_abi_release_can_be_replaced(self):
        previous, _ = pair()
        del previous["apks"]["armeabi-v7a"]
        previous["build_id"] = "20261202T202846000001Z"
        for item in previous["apks"].values():
            item["build_id"] = previous["build_id"]
        api = DevGitHub(previous)
        self.publish(api)
        self.assertEqual(set(p.state_from(api.release)["apks"]), set(p.dev.PUBLISH_ABIS))


if __name__ == "__main__":
    unittest.main()
