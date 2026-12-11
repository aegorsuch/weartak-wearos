"""Publish verified Dev APKs and their corresponding source to a separate prerelease."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import sys
import urllib.parse

if __package__:
    from . import dev_lane as dev, publish_github_release as production
else:
    import dev_lane as dev
    import publish_github_release as production


TAG = "WearTAK-Dev"
MARKER = "weartak-dev-v1"
START = "<!-- weartak-dev-managed:start -->"
END = "<!-- weartak-dev-managed:end -->"
TOKEN = "WEARTAK_PERSONAL_GITHUB_DEV_TOKEN"
BUILD_ID = r"[0-9]{8}T[0-9]{12}Z"
VERSION = r"[0-9]+(?:\.[0-9]+){2,3}"
DIGEST = r"[0-9a-f]{64}"
ASSET = re.compile(rf"WearTAK-Dev-{VERSION}-b({BUILD_ID})-g[0-9a-f]{{12}}"
                   r"(?:-(?:arm64-v8a|x86_64|armeabi-v7a))?\.apk")
PATCH_ASSET = re.compile(rf"WearTAK-Dev-{VERSION}-b({BUILD_ID})-g[0-9a-f]{{12}}-source\.patch")
SHARED = ("source_sha", "package", "version_name", "version_code", "signer_sha256", "sdk_sha256")


def state_from(release):
    matches = re.findall(rf"<!-- {MARKER} (.*?) -->", release.get("body") or "")
    if (release.get("tag_name") != TAG or release.get("prerelease") is not True
            or len(matches) != 1):
        raise dev.DevError("Existing Dev release is unowned or not the separate Dev prerelease.")
    state = json.loads(matches[0])
    if not isinstance(state, dict):
        raise dev.DevError("Invalid Dev release provenance; refusing modification.")
    if "apks" in state:
        apks = state["apks"]
        valid_apks = (isinstance(apks, dict)
                      and set(apks) in (set(dev.PUBLISH_ABIS), {"arm64-v8a", "x86_64"})
                      and all(isinstance(item, dict)
                              and re.fullmatch(DIGEST, item.get("apk_sha256", ""))
                              and re.fullmatch(BUILD_ID, item.get("build_id", ""))
                              for item in apks.values())
                      and state.get("build_id") == max(item["build_id"] for item in apks.values()))
    else:
        valid_apks = re.fullmatch(DIGEST, state.get("apk_sha256", ""))
    if (not re.fullmatch(BUILD_ID, state.get("build_id", ""))
            or not re.fullmatch(r"[0-9a-f]{40}", state.get("source_sha", ""))
            or not re.fullmatch(DIGEST, state.get("signer_sha256", ""))
            or not re.fullmatch(VERSION, state.get("version_name", ""))
            or type(state.get("version_code")) is not int
            or ("patch_sha256" in state and (not isinstance(state["patch_sha256"], str)
                                               or not re.fullmatch(DIGEST, state["patch_sha256"])))
            or not valid_apks
            or state.get("package") != "com.weartak.wearos.dev"):
        raise dev.DevError("Invalid Dev release provenance; refusing modification.")
    return state


def body_for(state, previous=None):
    if "apks" in state:
        hashes = "".join(f"- APK SHA256 ({abi}): `{state['apks'][abi]['apk_sha256']}`\n"
                         for abi in dev.PUBLISH_ABIS if abi in state["apks"])
    else:
        hashes = f"- APK SHA256: `{state['apk_sha256']}`\n"
    source = f"- Source: https://github.com/{production.PERSONAL_REPO}/commit/{state['source_sha']}\n"
    if "patch_sha256" in state:
        prefix = f"WearTAK-Dev-{state['version_name']}-b{state['build_id']}-g{state['source_sha'][:12]}"
        url = f"https://github.com/{production.PERSONAL_REPO}/releases/download/{TAG}/{prefix}-source.patch"
        source = (f"- Experimental source: apply [source patch]({url}) to "
                  f"[base commit](https://github.com/{production.PERSONAL_REPO}/commit/{state['source_sha']}) "
                  "with `git apply --binary --allow-empty`; the base alone may not reproduce the APKs.\n"
                  f"- Source patch SHA256: `{state['patch_sha256']}`\n")
    block = (
        f"{START}\n"
        "Internally signed WearTAK Dev; separate package/key/data from production.\n\n"
        f"- Package: `{state['package']}`\n"
        f"- APK version: {state['version_name']} ({state['version_code']})\n"
        f"{source}"
        f"{hashes}"
        f"- Dev certificate SHA256: `{state['signer_sha256']}`\n\n"
        f"<!-- {MARKER} {json.dumps(state, sort_keys=True)} -->\n{END}"
    )
    if previous is None:
        return block
    text = previous.get("body") or ""
    if text.count(START) != 1 or text.count(END) != 1:
        raise dev.DevError("Ambiguous Dev managed boundaries; existing notes preserved.")
    start, end = text.index(START), text.index(END)
    marker = re.search(rf"<!-- {MARKER} .*? -->", text)
    if not marker or not start + len(START) <= marker.start() < marker.end() <= end:
        raise dev.DevError("Invalid Dev managed boundaries; existing notes preserved.")
    return text[:start] + block + text[end + len(END):]


def verified_local(root, env):
    head = dev.git(root, "rev-parse", "HEAD")
    receipts = {}
    for abi in dev.PUBLISH_ABIS:
        path = root / dev.STATE / abi / "verified-build.json"
        if not path.is_file():
            raise dev.DevError(f"Missing verified Dev receipt for {abi}; build all ABIs before publishing.")
        receipt = json.loads(path.read_text(encoding="utf-8"))
        if receipt.get("source_sha") != head or not re.fullmatch(r"[0-9a-f]{40}", head):
            raise dev.DevError("Dev APKs must be built from the same unchanged source HEAD.")
        if receipt.get("abi") != abi or not re.fullmatch(BUILD_ID, receipt.get("build_id", "")):
            raise dev.DevError(f"Invalid Dev build identity or ABI in {abi} receipt.")
        receipts[abi] = receipt
    first = receipts[dev.PUBLISH_ABIS[0]]
    snapshot = None
    if "source_base" in first:
        base = first["source_base"]
        if not isinstance(base, str) or not re.fullmatch(r"[0-9a-f]{40}", base):
            raise dev.DevError("Invalid Dev source base.")
        snapshot = dev.source_snapshot(root, base)
        patch_hash = hashlib.sha256(snapshot[2]).hexdigest()
        if snapshot[0] != head or snapshot[1] != base:
            raise dev.DevError("Dev source base or HEAD changed.")
        for abi, receipt in receipts.items():
            path = root / dev.STATE / abi / "source.patch"
            if (receipt.get("source_base") != base or receipt.get("patch_sha256") != patch_hash
                    or not path.is_file() or path.read_bytes() != snapshot[2]):
                raise dev.DevError("Dev APKs must match the same unchanged source patch.")
    elif any(receipt.get("dirty") is not False or "source_base" in receipt for receipt in receipts.values()) \
            or dev.git(root, "status", "--porcelain", "--untracked-files=all"):
        raise dev.DevError("Dev publication requires clean source or verified source patch receipts.")
    _, sdk_hash = dev.sdk_inputs(root)
    signing, cert = dev.signing_environment(root, env)
    apksigner, aapt = dev.android_tools(signing)
    state = {key: receipts[dev.PUBLISH_ABIS[0]][key] for key in SHARED}
    contents = {}
    if snapshot is not None:
        state["source_sha"] = snapshot[1]
        state["patch_sha256"] = patch_hash
        contents["source.patch"] = snapshot[2]
    state["apks"] = {}
    for abi, receipt in receipts.items():
        actual = dev.verify_apk(root, apksigner, aapt, cert, abi, signing, directory=root / dev.STATE / abi)
        if any(receipt.get(key) != value for key, value in actual.items()) or receipt.get("sdk_sha256") != sdk_hash:
            raise dev.DevError(f"Dev {abi} APK differs from verified build receipt; rebuild before publication.")
        if any(receipt[key] != first[key] for key in SHARED):
            raise dev.DevError("Dev APKs must match source, version, signer, package and SDK.")
        if not re.fullmatch(VERSION, actual["version_name"]):
            raise dev.DevError("Expected local numeric Dev version, not a production pipeline build.")
        contents[abi] = Path(actual["apk"]).read_bytes()
        if hashlib.sha256(contents[abi]).hexdigest() != actual["apk_sha256"]:
            raise dev.DevError(f"Dev {abi} APK changed during publication verification.")
        state["apks"][abi] = {key: receipt[key] for key in ("build_id", "apk_sha256")}
    if (dev.git(root, "rev-parse", "HEAD") != head
            or (snapshot is not None and dev.source_snapshot(root, snapshot[1]) != snapshot)
            or (snapshot is None and dev.git(root, "status", "--porcelain", "--untracked-files=all"))):
        raise dev.DevError("Source changed during Dev APK verification.")
    state["build_id"] = max(item["build_id"] for item in state["apks"].values())
    return state, contents


def publish(api, root=dev.ROOT, env=None):
    state, contents = verified_local(root, os.environ if env is None else env)
    production.verify_destination(api)
    mirrored = api.request("GET", f"commits/{state['source_sha']}", missing_ok=True)
    if not mirrored or mirrored.get("sha") != state["source_sha"]:
        raise dev.DevError("Dev corresponding source is absent from approved public mirror. Publish source only with separate authorization.")
    if not api.request("GET", f"git/ref/tags/{TAG}", missing_ok=True):
        raise dev.DevError("Provision fixed WearTAK-Dev tag separately; publisher never creates or moves tags.")
    release = api.request("GET", f"releases/tags/{TAG}", missing_ok=True)
    if release:
        previous = state_from(release)
        if previous["build_id"] > state["build_id"]:
            print("Skipping superseded Dev build; newer build already owns Dev channel.")
            return
        if previous["build_id"] == state["build_id"] and previous != state:
            raise dev.DevError("Same Dev build identity has different provenance; refusing replacement.")
        if (previous["signer_sha256"] != state["signer_sha256"]
                or previous["version_code"] > state["version_code"]):
            raise dev.DevError("Dev replacement would change signer or downgrade installed APKs.")
    prefix = f"WearTAK-Dev-{state['version_name']}-b{state['build_id']}-g{state['source_sha'][:12]}"
    title = f"Latest Dev ({state['version_name']}-b{state['build_id']})"
    body = body_for(state, release)
    if not release:
        release = api.request("POST", "releases", dict(
            tag_name=TAG, name=title, body=body, draft=True, prerelease=True, make_latest="false",
        ))
    release_id = release["id"]
    items = api.assets(release_id)
    keepers = {}
    for key in (("source.patch",) if "patch_sha256" in state else ()) + dev.PUBLISH_ABIS:
        name = f"{prefix}-{key}" if key == "source.patch" else f"{prefix}-{key}.apk"
        payload = contents[key]
        existing = next((item for item in items if item.get("name") == name), None)
        if existing is not None and existing.get("label") != name:
            raise dev.DevError("Dev asset name collision; unrelated asset preserved.")
        if existing is None:
            query = urllib.parse.urlencode(dict(name=name, label=name))
            existing = api.request("POST", f"releases/{release_id}/assets?{query}", payload, binary=True)
        if (existing.get("name") != name or existing.get("label") != name
                or existing.get("state") != "uploaded" or existing.get("size") != len(payload)
                or api.download_digest(existing["id"]) !=
                (len(payload), state["patch_sha256"] if key == "source.patch" else state["apks"][key]["apk_sha256"])):
            raise dev.DevError(f"Dev {key} upload failed download/hash verification; older Dev assets retained.")
        keepers[key] = dict(asset_id=existing["id"], asset_name=name, size=len(payload))

    def keepers_present(items):
        return all(any(a["id"] == keeper["asset_id"] and a.get("name") == keeper["asset_name"]
                       and a.get("label") == keeper["asset_name"] and a.get("state") == "uploaded"
                       and a.get("size") == keeper["size"] for a in items) for keeper in keepers.values())

    live = api.request("GET", f"releases/{release_id}")
    if state_from(live)["build_id"] > state["build_id"] or live.get("body") != release.get("body"):
        raise dev.DevError("Dev release changed during upload; no metadata update or pruning.")
    if not keepers_present(api.assets(release_id)):
        raise dev.DevError("Verified Dev APK set incomplete; no metadata update or pruning.")
    if verified_local(root, os.environ if env is None else env) != (state, contents):
        raise dev.DevError("Dev source or build changed during upload; no metadata update or pruning.")
    api.request("PATCH", f"releases/{release_id}", dict(
        name=title, body=body, draft=False, prerelease=True, make_latest="false",
    ))
    confirmed = api.request("GET", f"releases/{release_id}")
    if (confirmed.get("draft") is not False or confirmed.get("name") != title
            or confirmed.get("body") != body or state_from(confirmed) != state):
        raise dev.DevError("Dev release readback differs; older Dev assets retained.")
    if not keepers_present(api.assets(release_id)):
        raise dev.DevError("Verified Dev APK set incomplete; older assets retained.")
    for item in api.assets(release_id):
        match = ASSET.fullmatch(item.get("name", "")) or PATCH_ASSET.fullmatch(item.get("name", ""))
        if not match or item.get("label") != item["name"] or match[1] >= state["build_id"]:
            continue
        if state_from(api.request("GET", f"releases/{release_id}")) != state:
            raise dev.DevError("Dev owner changed during retention; cleanup stopped.")
        current_assets = api.assets(release_id)
        if not keepers_present(current_assets):
            raise dev.DevError("Verified Dev APK set incomplete; older assets retained.")
        current = next((a for a in current_assets if a["id"] == item["id"]), None)
        if current is None:
            continue
        if current.get("name") != item["name"] or current.get("label") != item["name"]:
            raise dev.DevError("Dev asset ownership changed during retention; cleanup stopped.")
        api.request("DELETE", f"releases/assets/{item['id']}")
        if any(a["id"] == item["id"] for a in api.assets(release_id)):
            raise dev.DevError("Dev asset deletion readback failed; retry newest publisher.")
    receipt = dict(state, tag=TAG, assets=keepers,
                   release_url=confirmed.get("html_url"))
    (root / dev.STATE / "published-dev.json").write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")
    print(f"Published {title}; production channel untouched.")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--publish", required=True, action="store_true",
                        help="Explicitly authorize this invocation to write only Dev prerelease")
    parser.parse_args(argv)
    try:
        token = os.environ.get(TOKEN)
        if not token:
            raise dev.DevError(f"Missing explicit Dev publication credential in {TOKEN}.")
        publish(production.GitHub(token))
    except (dev.DevError, production.PublishError, OSError, ValueError, KeyError, TypeError) as error:
        message = str(error) if isinstance(error, (dev.DevError, production.PublishError)) else type(error).__name__
        print(f"ERROR: {message}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
