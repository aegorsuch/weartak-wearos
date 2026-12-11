"""Local, incremental WearTAK Dev builds and clean canonical-release baseline sync."""

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
import urllib.request
import zipfile

if __package__:
    from . import build_plugin_sdk, publish_github_release as publisher
else:
    import build_plugin_sdk
    import publish_github_release as publisher


ROOT = Path(__file__).resolve().parents[1]
CANONICAL = "https://git.tak.gov/core/weartak-core/wearos-tak-civ.git"
PRODUCTION_CERT = "1579b600cd84e619e76a91c2db6b031938c999bc2aad926b9a51ec2b166d348d"
STATE = Path(".gradle/dev-lane")
GRADLE_DEFAULT_ABI = "armeabi-v7a"
DEV_ABIS = (GRADLE_DEFAULT_ABI, "arm64-v8a", "x86_64")
SIGNING = (
    "WEARTAK_DEBUG_KEYSTORE_FILE", "WEARTAK_DEBUG_STORE_PASSWORD",
    "WEARTAK_DEBUG_KEY_ALIAS", "WEARTAK_DEBUG_KEY_PASSWORD", "WEARTAK_DEV_CERT_SHA256",
)


class DevError(Exception):
    pass


def command(args, root=ROOT, *, binary=False, env=None):
    result = subprocess.run(args, cwd=root, env=env, capture_output=True, check=False,
                            text=not binary)
    if result.returncode:
        # Keytool and dependency errors can contain credentials. Do not echo stderr.
        raise DevError(f"{Path(args[0]).name} failed (exit {result.returncode}); no verified Dev APK.")
    return result.stdout if binary else result.stdout.strip()


def git(root, *args):
    return command(["git", *args], root)


def ancestry(root, older, newer):
    result = subprocess.run(["git", "merge-base", "--is-ancestor", older, newer],
                            cwd=root, capture_output=True, check=False)
    if result.returncode not in (0, 1):
        raise DevError("Cannot establish canonical ancestry; fetch complete history.")
    return result.returncode == 0


def sync(root=ROOT):
    if git(root, "status", "--porcelain", "--untracked-files=all"):
        raise DevError("Baseline sync requires a clean worktree, including untracked files. Nothing changed.")
    url = f"https://api.github.com/repos/{publisher.PERSONAL_REPO}/releases/tags/{publisher.TAG}"
    request = urllib.request.Request(url, headers={"Accept": "application/vnd.github+json"})
    with urllib.request.urlopen(request, timeout=30) as response:
        release = json.load(response)
    if release.get("draft") is not False or release.get("prerelease") is not False:
        raise DevError("Production baseline must be explicitly published/stable, not draft or prerelease.")
    state = publisher.state_from(release, "6739")
    sha, digest = state.get("source_sha", ""), state.get("sha256", "")
    if (not re.fullmatch(r"[0-9a-f]{40}", sha)
            or not re.fullmatch(r"[0-9a-f]{64}", digest)):
        raise DevError("Published production baseline has invalid source/hash.")
    # Fetch only canonical main, never an in-flight MR or the personal mirror's branch.
    git(root, "fetch", "--no-tags", "--no-recurse-submodules", CANONICAL, "refs/heads/main")
    main = git(root, "rev-parse", "FETCH_HEAD")
    if not ancestry(root, sha, main):
        raise DevError("Published production source is not on canonical main.")
    head = git(root, "rev-parse", "HEAD")
    if not ancestry(root, head, sha):
        raise DevError("Worktree is ahead/diverged from production baseline; preserve work. No reset/rebase attempted.")
    if git(root, "status", "--porcelain", "--untracked-files=all"):
        raise DevError("Worktree changed during baseline lookup; sync stopped.")
    git(root, "-c", "core.hooksPath=" + os.devnull, "merge", "--ff-only", sha)
    if git(root, "rev-parse", "HEAD") != sha:
        raise DevError("Baseline SHA readback failed.")
    directory = root / STATE
    directory.mkdir(parents=True, exist_ok=True)
    (directory / "baseline.json").write_text(json.dumps(state, indent=2) + "\n", encoding="utf-8")
    print(f"Dev source aligned with production p{state['pipeline_iid']}: {sha}")


def signing_environment(root, env):
    missing = [key for key in SIGNING if not env.get(key, "").strip()]
    if missing:
        raise DevError("Provision dedicated internal Dev signing; missing: " + ", ".join(missing))
    expected = env["WEARTAK_DEV_CERT_SHA256"].lower()
    if not re.fullmatch(r"[0-9a-f]{64}", expected) or expected == PRODUCTION_CERT:
        raise DevError("Dev certificate pin must be SHA256 of a dedicated non-production certificate.")
    key = Path(env["WEARTAK_DEBUG_KEYSTORE_FILE"])
    if not key.is_absolute():
        key = root / key
    if not key.is_file():
        raise DevError("Dedicated Dev keystore not found at configured path; provision it before building.")
    key = key.resolve(strict=True)
    if env["WEARTAK_DEBUG_KEY_ALIAS"].lower() == "androiddebugkey":
        raise DevError("Default Android debug signing is not a dedicated internal Dev identity.")
    if key.is_relative_to(root.resolve()):
        raise DevError("Keep dedicated Dev keystore outside the source worktree.")
    result = dict(env, WEARTAK_DEBUG_KEYSTORE_FILE=str(key))
    cert = command([
        "keytool", "-exportcert", "-keystore", str(key),
        "-alias", result["WEARTAK_DEBUG_KEY_ALIAS"],
        "-storepass:env", "WEARTAK_DEBUG_STORE_PASSWORD",
    ], root, binary=True, env=result)
    if hashlib.sha256(cert).hexdigest() != expected:
        raise DevError("Dev keystore certificate does not match approved pin; refusing build.")
    return result, expected


def sdk_inputs(root, aar=None):
    pin = json.loads((root / "ci/plugin-sdk.json").read_text(encoding="utf-8"))
    platform = "windows" if os.name == "nt" else sys.platform
    expected = pin["release_sha256"].get(platform)
    if not expected:
        raise DevError(f"No reviewed {platform} plugin SDK hash in ci/plugin-sdk.json; "
                       "obtain canonical candidate verification before local builds.")
    identity = f"{pin['commit'][:12]}-{pin['overlay']['source_sha256'][:12]}"
    checkout = root / ".gradle/sdk" / identity
    path = aar.resolve(strict=True) if aar else checkout / "build/outputs/aar/weartak-plugin-sdk-release.aar"
    if not path.is_file():
        raise DevError("Missing pinned SDK. Run ci/build_plugin_sdk.py with an authorized --local-source.")
    try:
        build_plugin_sdk.verify_hash(path, expected)
    except RuntimeError as error:
        raise DevError("Local plugin SDK AAR does not match reviewed platform hash; rebuild pinned SDK.") from error
    for notice in ("LICENSE", "LICENSE-ADDITIONAL-PERMISSION.md"):
        if not (checkout / notice).is_file():
            raise DevError("Missing SDK notices; restore using ci/build_plugin_sdk.py, not a bare AAR copy.")
    return path, expected


def android_tools(env):
    home = env.get("ANDROID_HOME") or env.get("ANDROID_SDK_ROOT")
    if not home:
        raise DevError("Set ANDROID_HOME to an existing Android SDK (platform 35/build-tools 35.0.0).")
    tools = Path(home) / "build-tools/35.0.0"
    suffix = ".bat" if os.name == "nt" else ""
    apksigner = tools / ("apksigner" + suffix)
    aapt = tools / ("aapt.exe" if os.name == "nt" else "aapt")
    if not apksigner.is_file() or not aapt.is_file():
        raise DevError("Existing Android SDK must provide build-tools 35.0.0 apksigner and aapt.")
    return apksigner, aapt


def gradle_args(root, abi, aar):
    if abi not in DEV_ABIS:
        raise DevError(f"Unsupported Dev ABI: {abi}")
    abi_override = [] if abi == GRADLE_DEFAULT_ABI else [f"-PweartakDebugAbi={abi}"]
    return [
        str(root / ("gradlew.bat" if os.name == "nt" else "gradlew")),
        "--daemon", "--build-cache", "--offline", "--console=plain", "--max-workers=2",
        "-Pandroid.builder.sdkDownload=false",
        *abi_override, f"-PweartakPluginSdkAar={aar}",
        ":app:assembleDebug",
    ]


PUBLISH_ABIS = ("arm64-v8a", "x86_64", "armeabi-v7a")


def verify_apk(root, apksigner, aapt, expected, abi, env, *, directory=None):
    if directory is None:
        directory = root / "app/build/outputs/apk/debug"
    metadata = json.loads((directory / "output-metadata.json").read_text(encoding="utf-8"))
    elements = metadata.get("elements", [])
    if (metadata.get("applicationId") != "com.weartak.wearos.dev"
            or metadata.get("variantName") != "debug" or len(elements) != 1
            or elements[0].get("filters") != [{"filterType": "ABI", "value": abi}]):
        raise DevError("Expected single-ABI com.weartak.wearos.dev debug metadata.")
    element = elements[0]
    apk = (directory / element["outputFile"]).resolve(strict=True)
    if apk.parent != directory.resolve() or apk.suffix != ".apk":
        raise DevError("Unexpected Dev APK output path.")
    signatures = command([str(apksigner), "verify", "--verbose", "--print-certs", str(apk)], root, env=env)
    certs = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]+)$",
                       signatures, re.M)
    if certs != [expected]:
        raise DevError("Built APK signer differs from dedicated Dev certificate pin.")
    badging = command([str(aapt), "dump", "badging", str(apk)], root, env=env)
    package = re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging, re.M)
    if (not package or package.groups() != (
            "com.weartak.wearos.dev", str(element["versionCode"]), element["versionName"])
            or not re.search(r"^application-debuggable(?:\s|$)", badging, re.M)):
        raise DevError("APK manifest package/version/debuggable differs from Dev metadata.")
    with zipfile.ZipFile(apk) as archive:
        abis = {name.split("/")[1] for name in archive.namelist() if name.startswith("lib/")}
        if abis != {abi}:
            raise DevError("APK native ABI set differs from requested single ABI.")
        for notice in ("LICENSE", "LICENSE-ADDITIONAL-PERMISSION.md"):
            if not archive.read(f"assets/licenses/weartak-plugin-sdk/{notice}"):
                raise DevError("APK SDK notice is empty.")
    return {
        "apk": str(apk), "package": package[1], "version_code": element["versionCode"],
        "version_name": element["versionName"], "abi": abi, "signer_sha256": expected,
        "apk_sha256": hashlib.sha256(apk.read_bytes()).hexdigest(), "bytes": apk.stat().st_size,
    }


def source_snapshot(root, base):
    head = git(root, "rev-parse", "HEAD")
    resolved = git(root, "rev-parse", "--verify", f"{base}^{{commit}}")
    if not re.fullmatch(r"[0-9a-f]{40}", resolved) or not ancestry(root, resolved, head):
        raise DevError("Dev source base must be an ancestor of the build HEAD.")
    if git(root, "ls-files", "--others", "--exclude-standard"):
        raise DevError("Untracked files cannot be included in the Dev source patch; track them before publication.")
    patch = command(["git", "diff", "--binary", "--full-index", "--no-ext-diff",
                     "--no-textconv", resolved, "--"], root, binary=True)
    if git(root, "rev-parse", "HEAD") != head:
        raise DevError("Source HEAD changed while capturing Dev source.")
    return head, resolved, patch


def build(root=ROOT, *, abi="arm64-v8a", aar=None, repeat=1, source_base=None):
    if os.environ.get("CI"):
        raise DevError("Dev lane is local-only; use existing gated CI for releases.")
    build_id = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S%fZ")
    directory = root / STATE
    directory.mkdir(parents=True, exist_ok=True)
    report_path = directory / "verified-build.json"
    report_path.unlink(missing_ok=True)
    if abi in PUBLISH_ABIS:
        stage = directory / abi
        (stage / report_path.name).unlink(missing_ok=True)
    # Check immutable inputs before invoking any build or provisioning software.
    sdk, sdk_hash = sdk_inputs(root, aar)
    env, cert = signing_environment(root, os.environ)
    if any(key.startswith("CI_") for key in env):
        raise DevError("Remove CI_* overrides before local Dev builds.")
    if shutil.which("java") is None or shutil.which("keytool") is None:
        raise DevError("Existing JDK 17 java/keytool required on PATH.")
    apksigner, aapt = android_tools(env)
    if not (root / "gradle/libs.versions.toml").is_file():
        raise DevError("Restore authorized gradle/libs.versions.toml dependency catalog before building.")
    head = git(root, "rev-parse", "HEAD")
    started_dirty = bool(git(root, "status", "--porcelain", "--untracked-files=all"))
    snapshot = source_snapshot(root, source_base) if source_base is not None else None
    if snapshot is not None and snapshot[0] != head:
        raise DevError("Source HEAD changed before Dev build.")
    timings = []
    for index in range(repeat):
        started = time.monotonic()
        result = subprocess.run(gradle_args(root, abi, sdk), cwd=root, env=env, check=False)
        elapsed = round(time.monotonic() - started, 3)
        if result.returncode:
            raise DevError(f"Dev Gradle build {index + 1} failed ({elapsed}s); no verified APK.")
        timings.append(elapsed)
    report = verify_apk(root, apksigner, aapt, cert, abi, env)
    if git(root, "rev-parse", "HEAD") != head:
        raise DevError("Source HEAD changed during build; verification receipt not written.")
    baseline_path = directory / "baseline.json"
    baseline = json.loads(baseline_path.read_text(encoding="utf-8")) if baseline_path.exists() else None
    if baseline is not None and not ancestry(root, baseline["source_sha"], head):
        raise DevError("Recorded production baseline is not an ancestor of this build; no aligned receipt.")
    finished_dirty = bool(git(root, "status", "--porcelain", "--untracked-files=all"))
    if snapshot is not None and source_snapshot(root, snapshot[1]) != snapshot:
        raise DevError("Source changed during Dev build; verification receipt not written.")
    report.update(build_id=build_id, source_sha=head,
                  dirty=started_dirty or finished_dirty,
                  production_baseline=baseline, sdk_sha256=sdk_hash,
                  gradle_seconds=timings)
    if snapshot is not None:
        report.update(source_base=snapshot[1], patch_sha256=hashlib.sha256(snapshot[2]).hexdigest())
    if abi in PUBLISH_ABIS and (not report["dirty"] or snapshot is not None):
        stage.mkdir(exist_ok=True)
        apk = Path(report["apk"])
        staged = stage / apk.name
        shutil.copyfile(apk, staged)
        shutil.copyfile(apk.parent / "output-metadata.json", stage / "output-metadata.json")
        if hashlib.sha256(staged.read_bytes()).hexdigest() != report["apk_sha256"]:
            raise DevError("Dev APK changed during publication staging; no verified receipt.")
        if snapshot is not None:
            (stage / "source.patch").write_bytes(snapshot[2])
        stage_receipt = stage / report_path.name
        temporary = stage_receipt.with_suffix(".tmp")
        temporary.write_text(json.dumps(dict(report, apk=str(staged)), indent=2) + "\n", encoding="utf-8")
        temporary.replace(stage_receipt)
    report_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    actions = parser.add_subparsers(dest="action", required=True)
    actions.add_parser("sync", help="Fast-forward clean existing worktree to published canonical source")
    builder = actions.add_parser("build", help="Build and verify only core debug APK; preserve warm Gradle state")
    builder.add_argument("--abi", choices=DEV_ABIS, default="arm64-v8a")
    builder.add_argument("--sdk-aar", type=Path, help="Reuse reviewed platform-pinned AAR; notices still required")
    builder.add_argument("--repeat", type=int, choices=(1, 2), default=1,
                         help="Use 2 to measure first invocation and warm no-change invocation")
    builder.add_argument("--source-base", help="Capture an exact patch against this public ancestor for Dev publication")
    args = parser.parse_args(argv)
    try:
        if args.action == "sync":
            sync()
        else:
            build(abi=args.abi, aar=args.sdk_aar, repeat=args.repeat, source_base=args.source_base)
    except (DevError, publisher.PublishError, OSError, ValueError, KeyError, RuntimeError) as error:
        message = str(error) if isinstance(error, DevError) else type(error).__name__
        print(f"ERROR: {message}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
