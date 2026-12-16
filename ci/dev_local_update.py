"""Build verified local Dev update APKs; never upload or install them."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

if __package__:
    from . import dev_lane, wear_version
else:
    import dev_lane
    import wear_version


ROOT = Path(__file__).resolve().parents[1]
CERT = Path("app/src/test/resources/weartak-dev-public-cert.der")
MAX_APK = 250 * 1024 * 1024
ARTIFACTS = {
    "catalog-universal": ("universal", frozenset(("armeabi-v7a", "x86_64"))),
    "watch": ("Watch-armeabi-v7a", frozenset(("armeabi-v7a",))),
    "emulator": ("Emulator-x86_64", frozenset(("x86_64",))),
}
def digest(path):
    value = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            value.update(chunk)
    return value.hexdigest()


def source(root):
    if dev_lane.git(root, "status", "--porcelain", "--untracked-files=all"):
        raise dev_lane.DevError("Update artifacts require clean, committed source.")
    sha = dev_lane.git(root, "rev-parse", "HEAD")
    if not re.fullmatch(r"[0-9a-f]{40}", sha):
        raise dev_lane.DevError("Invalid source commit.")
    urls = dev_lane.git(root, "remote", "-v").splitlines()
    if not any(re.search(r"(?:github\.com[:/]aegorsuch/weartak-wearos)(?:\.git)?\s", line) for line in urls):
        raise dev_lane.DevError("An aegorsuch/weartak-wearos GitHub remote is required.")
    return sha


def verify_outputs(root, aapt, apksigner, cert, code, name, env):
    directory = root / "app/build/outputs/apk/debug"
    metadata = json.loads((directory / "output-metadata.json").read_text(encoding="utf-8"))
    elements = metadata.get("elements", [])
    if (metadata.get("applicationId") != "com.weartak.wearos.dev"
            or metadata.get("variantName") != "debug" or len(elements) != 3):
        raise dev_lane.DevError("Expected universal and two split Dev APK metadata entries.")
    expected_filters = ([], [{"filterType": "ABI", "value": "armeabi-v7a"}],
                        [{"filterType": "ABI", "value": "x86_64"}])
    if (any(sum(element.get("filters") == filters for element in elements) != 1
            for filters in expected_filters)
            or any(element.get("versionCode") != code or element.get("versionName") != name
                   for element in elements)):
        raise dev_lane.DevError("Dev APK metadata filters or versions are invalid.")
    results = {}
    native = {}
    for role, (suffix, abis) in ARTIFACTS.items():
        filters = [] if role == "catalog-universal" else [
            {"filterType": "ABI", "value": "armeabi-v7a" if role == "watch" else "x86_64"}
        ]
        element = next(element for element in elements if element["filters"] == filters)
        filename = element.get("outputFile", "")
        if not filename or Path(filename).name != filename or not filename.endswith(".apk"):
            raise dev_lane.DevError("Invalid APK output filename.")
        apk = (directory / filename).resolve(strict=True)
        if apk.parent != directory.resolve() or not 0 < apk.stat().st_size <= MAX_APK:
            raise dev_lane.DevError("APK path or size is invalid.")
        signatures = dev_lane.command([str(apksigner), "verify", "--verbose", "--print-certs", str(apk)], root, env=env)
        signers = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]+)$", signatures, re.M)
        if [signer.lower() for signer in signers] != [cert]:
            raise dev_lane.DevError("APK signer differs from approved Dev certificate.")
        badging = dev_lane.command([str(aapt), "dump", "badging", str(apk)], root, env=env)
        expected = f"package: name='com.weartak.wearos.dev' versionCode='{code}' versionName='{name}'"
        if not badging.startswith(expected) or not re.search(r"^application-debuggable(?:\s|$)", badging, re.M):
            raise dev_lane.DevError("APK package, version or debuggable flag is invalid.")
        with zipfile.ZipFile(apk) as archive:
            entries = archive.namelist()
            if len(entries) != len(set(entries)) or archive.testzip() is not None:
                raise dev_lane.DevError("APK archive is corrupt or has duplicate entries.")
            libs = {}
            for entry in entries:
                parts = entry.split("/")
                if len(parts) == 3 and parts[0] == "lib" and parts[2]:
                    value = hashlib.sha256()
                    with archive.open(entry) as stream:
                        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                            value.update(chunk)
                    libs.setdefault(parts[1], {})[parts[2]] = value.hexdigest()
            if set(libs) != abis or any(not values for values in libs.values()):
                raise dev_lane.DevError("APK native ABI set is invalid.")
            for notice in ("LICENSE", "LICENSE-ADDITIONAL-PERMISSION.md"):
                if not archive.read("assets/licenses/weartak-plugin-sdk/" + notice):
                    raise dev_lane.DevError("APK SDK notice is empty.")
        results[role] = (apk, suffix, sorted(abis), digest(apk))
        native[role] = libs
    if (set(native["catalog-universal"]["armeabi-v7a"]) != set(native["catalog-universal"]["x86_64"])
            or native["catalog-universal"]["armeabi-v7a"] != native["watch"]["armeabi-v7a"]
            or native["catalog-universal"]["x86_64"] != native["emulator"]["x86_64"]):
        raise dev_lane.DevError("Universal and split native libraries do not match.")
    return results


def build(root, output, code, floor, env):
    if (env.get("CI") or env.get("GITLAB_CI") or any(key.startswith("CI_") for key in env)):
        raise dev_lane.DevError("Dev update builds are local only.")
    if not 0 < floor < code <= 2100000000:
        raise dev_lane.DevError("Version code must exceed the verified installed/released version floor.")
    if output.exists() or not output.parent.is_dir():
        raise dev_lane.DevError("Output must be a new directory with an existing parent.")
    if output.resolve().is_relative_to(root.resolve()):
        raise dev_lane.DevError("Output must be outside the source checkout.")
    sha = source(root)
    name, _ = wear_version.read_manifest(root)
    sdk, _ = dev_lane.sdk_inputs(root)
    signing, cert = dev_lane.signing_environment(root, env)
    if cert != digest(root / CERT):
        raise dev_lane.DevError("Dev signing certificate differs from the distributed Dev certificate.")
    apksigner, aapt = dev_lane.android_tools(signing)
    if not shutil.which("java") or not shutil.which("keytool"):
        raise dev_lane.DevError("Existing JDK 17 java/keytool required on PATH.")
    args = dev_lane.gradle_args(root, "armeabi-v7a", sdk)
    args[-1:-1] = ["-PweartakLocalDevUpdate=true", f"-PweartakLocalDevVersionCode={code}"]
    result = subprocess.run(args, cwd=root, env=signing, check=False)
    if result.returncode:
        raise dev_lane.DevError("Local Dev update build failed; no artifacts prepared.")
    artifacts = verify_outputs(root, aapt, apksigner, cert, code, name, signing)
    if source(root) != sha:
        raise dev_lane.DevError("Source changed during build.")
    stem = f"WearTAK-Dev-{name}-vc{code}-g{sha[:12]}"
    with tempfile.TemporaryDirectory(prefix=".weartak-dev-", dir=output.parent) as temp:
        work = Path(temp)
        for apk, suffix, _, expected_hash in artifacts.values():
            filename = f"{stem}-{suffix}.apk"
            target = work / filename
            shutil.copyfile(apk, target)
            if digest(target) != expected_hash:
                raise dev_lane.DevError("APK changed while preparing output.")
        if source(root) != sha:
            raise dev_lane.DevError("Source changed during output preparation.")
        work.rename(output)
    print(f"Prepared verified local Dev artifacts in {output}; not published or installed.")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version-code", type=int, required=True)
    parser.add_argument("--minimum-exclusive-version", type=int, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        build(ROOT, args.output.resolve(), args.version_code, args.minimum_exclusive_version, os.environ)
    except (dev_lane.DevError, OSError, ValueError, KeyError, zipfile.BadZipFile) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
