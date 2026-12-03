"""Publish a verified, clean, mirrored-source Dev APK to its separate prerelease."""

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
ASSET = re.compile(r"WearTAK-Dev-[0-9]+(?:\.[0-9]+){2,3}-b(" + BUILD_ID + r")-g[0-9a-f]{12}\.apk")


def state_from(release):
    matches = re.findall(rf"<!-- {MARKER} (.*?) -->", release.get("body") or "")
    if (release.get("tag_name") != TAG or release.get("prerelease") is not True
            or len(matches) != 1):
        raise dev.DevError("Existing Dev release is unowned or not the separate Dev prerelease.")
    state = json.loads(matches[0])
    if not isinstance(state, dict):
        raise dev.DevError("Invalid Dev release provenance; refusing modification.")
    if (not re.fullmatch(BUILD_ID, state.get("build_id", ""))
            or not re.fullmatch(r"[0-9a-f]{40}", state.get("source_sha", ""))
            or not re.fullmatch(r"[0-9a-f]{64}", state.get("apk_sha256", ""))
            or state.get("package") != "com.weartak.wearos.dev"):
        raise dev.DevError("Invalid Dev release provenance; refusing modification.")
    return state


def body_for(state, previous=None):
    block = (
        f"{START}\n"
        "Internally signed WearTAK Dev; separate package/key/data from production.\n\n"
        f"- Package: `{state['package']}`\n"
        f"- APK version: {state['version_name']} ({state['version_code']})\n"
        f"- Source: https://github.com/{production.PERSONAL_REPO}/commit/{state['source_sha']}\n"
        f"- APK SHA256: `{state['apk_sha256']}`\n"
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
    receipt = json.loads((root / dev.STATE / "verified-build.json").read_text(encoding="utf-8"))
    if (receipt.get("dirty") is not False
            or dev.git(root, "status", "--porcelain", "--untracked-files=all")
            or dev.git(root, "rev-parse", "HEAD") != receipt.get("source_sha")):
        raise dev.DevError("Public Dev publication requires clean, unchanged, traceable source; local dirty builds remain local.")
    if not re.fullmatch(BUILD_ID, receipt.get("build_id", "")):
        raise dev.DevError("Missing unique Dev build identity; rebuild with current Dev lane.")
    if not re.fullmatch(r"[0-9a-f]{40}", receipt.get("source_sha", "")):
        raise dev.DevError("Invalid Dev source SHA.")
    if receipt.get("abi") not in ("arm64-v8a", "x86_64"):
        raise dev.DevError("Invalid Dev ABI in build receipt.")
    _, sdk_hash = dev.sdk_inputs(root)
    signing, cert = dev.signing_environment(root, env)
    apksigner, aapt = dev.android_tools(signing)
    actual = dev.verify_apk(root, apksigner, aapt, cert, receipt.get("abi"), signing)
    if any(receipt.get(key) != value for key, value in actual.items()) or receipt.get("sdk_sha256") != sdk_hash:
        raise dev.DevError("Dev APK differs from verified build receipt; rebuild before publication.")
    if not re.fullmatch(r"[0-9]+(?:\.[0-9]+){2,3}", actual["version_name"]):
        raise dev.DevError("Expected local numeric Dev version, not a production pipeline build.")
    contents = Path(actual["apk"]).read_bytes()
    if hashlib.sha256(contents).hexdigest() != actual["apk_sha256"]:
        raise dev.DevError("Dev APK changed during publication verification.")
    state = {key: receipt[key] for key in (
        "build_id", "source_sha", "package", "version_name", "version_code",
        "signer_sha256", "apk_sha256", "sdk_sha256",
    )}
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
    name = f"WearTAK-Dev-{state['version_name']}-b{state['build_id']}-g{state['source_sha'][:12]}.apk"
    title = f"Latest Dev ({state['version_name']}-b{state['build_id']})"
    body = body_for(state, release)
    if not release:
        release = api.request("POST", "releases", dict(
            tag_name=TAG, name=title, body=body, draft=True, prerelease=True, make_latest="false",
        ))
    release_id = release["id"]
    items = api.assets(release_id)
    existing = next((item for item in items if item.get("name") == name), None)
    if existing is not None and existing.get("label") != name:
        raise dev.DevError("Dev asset name collision; unrelated asset preserved.")
    if existing is None:
        query = urllib.parse.urlencode(dict(name=name, label=name))
        existing = api.request("POST", f"releases/{release_id}/assets?{query}", contents, binary=True)
    if (existing.get("name") != name or existing.get("label") != name
            or existing.get("state") != "uploaded" or existing.get("size") != len(contents)
            or api.download_digest(existing["id"]) != (len(contents), state["apk_sha256"])):
        raise dev.DevError("Dev upload failed download/hash verification; older Dev assets retained.")
    live = api.request("GET", f"releases/{release_id}")
    if state_from(live)["build_id"] > state["build_id"] or live.get("body") != release.get("body"):
        raise dev.DevError("Dev release changed during upload; no metadata update or pruning.")
    api.request("PATCH", f"releases/{release_id}", dict(
        name=title, body=body, draft=False, prerelease=True, make_latest="false",
    ))
    confirmed = api.request("GET", f"releases/{release_id}")
    if (confirmed.get("draft") is not False or confirmed.get("name") != title
            or confirmed.get("body") != body or state_from(confirmed) != state):
        raise dev.DevError("Dev release readback differs; older Dev assets retained.")
    def keeper_present(items):
        return any(a["id"] == existing["id"] and a.get("name") == name
                   and a.get("label") == name and a.get("state") == "uploaded"
                   and a.get("size") == len(contents) for a in items)
    if not keeper_present(api.assets(release_id)):
        raise dev.DevError("Verified Dev APK disappeared; older assets retained.")
    for item in api.assets(release_id):
        match = ASSET.fullmatch(item.get("name", ""))
        if not match or item.get("label") != item["name"] or match[1] >= state["build_id"]:
            continue
        if state_from(api.request("GET", f"releases/{release_id}")) != state:
            raise dev.DevError("Dev owner changed during retention; cleanup stopped.")
        current_assets = api.assets(release_id)
        if not keeper_present(current_assets):
            raise dev.DevError("Verified Dev APK disappeared; older assets retained.")
        current = next((a for a in current_assets if a["id"] == item["id"]), None)
        if current is None:
            continue
        if current.get("name") != item["name"] or current.get("label") != item["name"]:
            raise dev.DevError("Dev asset ownership changed during retention; cleanup stopped.")
        api.request("DELETE", f"releases/assets/{item['id']}")
        if any(a["id"] == item["id"] for a in api.assets(release_id)):
            raise dev.DevError("Dev asset deletion readback failed; retry newest publisher.")
    receipt = dict(state, tag=TAG, asset_id=existing["id"], asset_name=name,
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
