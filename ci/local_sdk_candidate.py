"""Build the current pinned SDK twice on Windows, without approving its hash."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import shutil
import subprocess
import sys
import tempfile
import time

if __package__:
    from . import build_plugin_sdk as sdk
else:
    import build_plugin_sdk as sdk


ROOT = Path(__file__).resolve().parents[1]


def validate_context(platform_name, environment, source):
    if platform_name != "win32" or environment.get("CI"):
        raise RuntimeError("Exact-pin local candidate mode requires Windows outside CI.")
    if source is None or not source.is_dir():
        raise RuntimeError("An existing independently authenticated --local-source Git repository is required.")
    if any(key.startswith("CI_") for key in environment):
        raise RuntimeError("Remove CI_* overrides; local candidate mode never impersonates CI.")


def preflight(root, env):
    home = Path(env.get("ANDROID_HOME", ""))
    if not env.get("ANDROID_HOME") or not home.is_dir():
        raise RuntimeError("Set ANDROID_HOME to the existing Windows Android SDK.")
    for name in ("platforms/android-34/android.jar", "build-tools/34.0.0/aapt2.exe"):
        if not (home / name).is_file():
            raise RuntimeError(f"Existing SDK component missing: {name}; no installation attempted.")
    gradle_home = Path(env.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    cached = gradle_home / "wrapper/dists/gradle-8.10.2-bin"
    if not any(cached.glob("*/gradle-8.10.2/bin/gradle.bat")):
        raise RuntimeError("Pinned Gradle 8.10.2 distribution is not already cached; no download attempted.")
    version = subprocess.run(["java", "-version"], cwd=root, env=env, capture_output=True,
                             text=True, check=True).stderr.splitlines()[0]
    if 'version "17.' not in version:
        raise RuntimeError("Existing JDK 17 required for exact-pin candidate builds.")
    return version


def candidate_arguments(wrapper):
    return sdk.build_arguments(wrapper, candidate=True) + [
        "--offline", "-Pandroid.builder.sdkDownload=false",
    ]


def checkout_source(checkout, source, pin, root):
    sdk.run("git", "init", "--quiet", cwd=checkout)
    sdk.run("git", "remote", "add", "origin", pin["repository"], cwd=checkout)
    sdk.fetch_source(checkout, pin["repository"], pin["commit"], source)
    sdk.run("git", "-c", "core.autocrlf=false", "checkout", "--quiet", "--detach",
            pin["commit"], cwd=checkout)
    if (sdk.run("git", "rev-parse", "HEAD", cwd=checkout) != pin["commit"]
            or sdk.run("git", "rev-parse", "HEAD^{tree}", cwd=checkout) != pin["tree"]):
        raise RuntimeError("Candidate SDK commit/tree differs from current immutable pin.")
    tracked = set(sdk.run("git", "ls-files", cwd=checkout).splitlines())
    sdk.restore_git_blob_bytes(checkout, tracked)
    added = sdk.apply_overlay(checkout, pin["overlay"], root=root)
    if tracked & added:
        raise RuntimeError("SDK overlay cannot replace canonical source.")
    untracked = set(sdk.run("git", "ls-files", "--others", "--exclude-standard",
                            cwd=checkout).splitlines())
    if untracked != added:
        raise RuntimeError("Candidate checkout contains unexpected files.")
    for name in ("LICENSE", "LICENSE-ADDITIONAL-PERMISSION.md"):
        if not (checkout / name).is_file():
            raise RuntimeError("Pinned SDK legal notices are missing.")


def failure_excerpt(result, env):
    text = (result.stdout + "\n" + result.stderr)[-6000:]
    for key, value in env.items():
        if value and any(word in key.upper() for word in ("PASSWORD", "TOKEN", "SECRET")):
            text = text.replace(value, "[REDACTED]")
    return sdk.sanitize_git_stderr(text)


def compare_candidates(runs):
    if len(runs) != 2 or runs[0]["aar_sha256"] != runs[1]["aar_sha256"]:
        raise RuntimeError("Independent Windows candidate AARs are not byte-identical; do not pin.")
    return runs[0]["aar_sha256"]


def build(source, output, root=ROOT):
    validate_context(sys.platform, os.environ, source)
    env = sdk.credential_free_environment()
    # SDK candidate assembly is unsigned; never pass production or Dev signing material.
    env = {key: value for key, value in env.items()
           if not key.startswith(("WEARTAK_RELEASE_", "WEARTAK_DEBUG_", "WEARTAK_DEV_"))}
    java = preflight(root, env)
    pin_path = root / "ci/plugin-sdk.json"
    pin_bytes = pin_path.read_bytes()
    pin = json.loads(pin_bytes)
    sdk.validate_repository(pin["repository"])
    output.mkdir(parents=True, exist_ok=False)
    report = dict(candidate_only=True, review_required=True, publishing=False,
                  runtime_pin_modified=False, platform="windows", java_version=java,
                  python_version=platform.python_version(), os_version=platform.platform(),
                  sdk_repository=pin["repository"], sdk_commit=pin["commit"], sdk_tree=pin["tree"],
                  pin_manifest_sha256=hashlib.sha256(pin_bytes).hexdigest(),
                  builder_sha256=hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
                  core_source_sha=sdk.run("git", "rev-parse", "HEAD", cwd=root),
                  overlay=pin["overlay"], runs=[], status="building")
    report_path = output / "candidate.json"
    try:
        for number in (1, 2):
            with tempfile.TemporaryDirectory(prefix=f"weartak-sdk-candidate-{number}-") as temp:
                checkout = Path(temp)
                checkout_source(checkout, source, pin, root)
                started = time.monotonic()
                result = subprocess.run(candidate_arguments(checkout / "gradlew.bat"),
                                        cwd=checkout, env=env, capture_output=True,
                                        text=True, check=False)
                elapsed = round(time.monotonic() - started, 3)
                if result.returncode:
                    report.update(status="failed", failed_run=number, failed_run_seconds=elapsed,
                                  error=failure_excerpt(result, env))
                    raise RuntimeError(
                        f"Candidate build {number} failed (exit {result.returncode}, {elapsed}s): "
                        + report["error"]
                    )
                aar = checkout / "build/outputs/aar/weartak-plugin-sdk-release.aar"
                digest = hashlib.sha256(aar.read_bytes()).hexdigest()
                shutil.copyfile(aar, output / f"candidate-{number}.aar")
                report["runs"].append(dict(number=number, seconds=elapsed, aar_sha256=digest))
        report.update(status="reproducible-candidate", aar_sha256=compare_candidates(report["runs"]))
        if pin_path.read_bytes() != pin_bytes:
            raise RuntimeError("Runtime pin changed during candidate build; do not use this report.")
    except (RuntimeError, OSError, subprocess.SubprocessError):
        report["status"] = "failed"
        raise
    finally:
        report_path.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2, sort_keys=True))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--local-source", required=True, type=Path)
    parser.add_argument("--output", type=Path, default=ROOT / ".gradle/dev-lane/windows-sdk-candidate")
    args = parser.parse_args(argv)
    try:
        build(args.local_source.resolve(strict=True), args.output.resolve())
    except (RuntimeError, OSError, ValueError, subprocess.SubprocessError) as error:
        message = str(error) if isinstance(error, RuntimeError) else type(error).__name__
        print(f"ERROR: {message}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
