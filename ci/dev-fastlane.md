# Local Dev lane (WEARTAK-404)

Production remains on the existing gated [canonical CI](https://git.tak.gov/core/weartak-core/wearos-tak-civ/-/pipelines).
Dev uses the existing `debug` variant: `com.weartak.wearos.dev`, separate
key/data, no R8/resource shrinking. Only `:app:assembleDebug` runs, including
the required host-services SDK library, not external plugin APK builds.
No TPC pipeline, upload, install, runner registration or OS service is
created by this lane.

Dev is for core testing. Its manifest neither declares nor requests the
signature-protected plugin binding permission, so it can coexist with
production-signed plugins but cannot bind to them. Release retains its existing
plugin permission and caller checks.

Plugin map previews open only through the host's Home and Settings UI, using
the non-exported `PluginMapPreviewActivity`. The exported `MapActivity` ignores
preview extras; ordinary map focus and SDK target/Bloodhound actions are unchanged.

## Signing once, then incremental builds

Windows helper, from the repository root:

```powershell
.\ci\dev-lane.ps1 -Action Init
.\ci\dev-lane.ps1 -Action Build -Abi armeabi-v7a -Repeat 2
```

`Init` is explicit and refuses to replace an existing identity. It creates a
dedicated persistent RSA key outside the checkout under
`%LOCALAPPDATA%\WearTAK\DevSigning`, restricts directory access to the current
Windows user, and protects the password with that user's Windows DPAPI.
Keep an authorized secure backup of the key and recoverable credentials;
DPAPI XML alone is not a portable backup. Losing the key prevents updates to
already distributed Dev installations. Never substitute production signing.
The helper restores process environment after every invocation.
PowerShell script execution must already be permitted by your administrator's
policy; this helper does not change or bypass execution policy. If scripts are
disabled, request approved enablement before provisioning/running it.

For an already provisioned dedicated key, invoke Python directly with these
environment variables populated by your approved secret store (not command-line
password arguments or committed files):

- `WEARTAK_DEBUG_KEYSTORE_FILE`: absolute path outside the source worktree.
- `WEARTAK_DEBUG_STORE_PASSWORD`, `WEARTAK_DEBUG_KEY_ALIAS`,
  `WEARTAK_DEBUG_KEY_PASSWORD`: dedicated internal identity.
- `WEARTAK_DEV_CERT_SHA256`: approved certificate SHA256, lowercase hex without colons.

```powershell
python .\ci\dev_lane.py build --abi armeabi-v7a --repeat 2
```

Select `armeabi-v7a` for 32-bit ARM watches. This uses the app's default
Gradle split without an ABI override; verification still requires that exact
split and native library ABI. `arm64-v8a` (the Dev helper default) and `x86_64`
remain explicit Gradle overrides for compatible devices or emulators.

The lane verifies the keystore against the pin before Gradle and checks the
actual APK signature afterward. Default `androiddebugkey` and the known
production certificate are rejected. No implicit signing fallback is accepted.
An existing properly provisioned Linux environment can run the same Python
command with its Linux paths/environment. No Docker image or SDK is installed
or assumed by the helper.

## Prerequisites and current platform limit

Existing JDK 17 (`java`, `keytool`), Git, Python 3.10+, Android platform 35 and
build-tools 35.0.0 are required. Set `ANDROID_HOME` to that existing SDK.
Restore the authorized ignored `gradle\libs.versions.toml` catalog. Private
dependencies still require normal authorized TAK Artifactory access, using
the existing `ARTIFACTORY_CONSUME_*`, `ARTIFACTORY_*` or `TAK_*` environment
credentials supported by `settings.gradle`. Do not log them.

Build the immutable SDK once with existing tooling:

```powershell
python .\ci\build_plugin_sdk.py --local-source C:\authorized-sdk-checkout
```

Use the [canonical plugin SDK](https://git.tak.gov/weartak-plugins/weartak-plugin-sdk)
checkout obtained with your authorized Git credential helper. This preserves
commit/tree/overlay/platform-hash and notice verification. Never disable those
checks or reuse the Linux digest as a Windows digest.

The current pin includes independently reviewed Linux and Windows AAR hashes.
Windows SHA256 is
`2a9b4ecd5cdc5dc6192b5e9d8cd6e035e50684f7d8b4f566e19131f838b391d0`,
from two separate, forced-uncached Windows assemblies of the current immutable
commit/tree/overlay (79.828s and 64.657s, shared dependency cache). These are SDK
candidate timings, **not Dev APK cold/warm timings**. Reviewer independently
hashed both AARs and matched source/tree/overlay and builder/manifest provenance
before approving the Windows entry; the Linux entry is unchanged.

For future exact-pin local candidate evidence, with existing Windows SDK/JDK
and cached Gradle/dependencies only:

```powershell
python .\ci\local_sdk_candidate.py --local-source C:\authorized-sdk-checkout
```

This separate local-only tool checks the current pin, builds twice in different
temporary checkouts with `--offline`, `--rerun-tasks`, `--no-build-cache`,
`--no-configuration-cache` and SDK downloading disabled, compares full AAR
hashes and writes quarantined AARs/provenance under
`.gradle\dev-lane\windows-sdk-candidate`. Existing output is never overwritten.
It does not sign, publish, mutate the pin or populate the runtime SDK cache;
an independently reviewed digest still needs explicit source-patch promotion.
Any failed verification, including changed pin bytes, marks its report failed.

The existing `--candidate-hash` procedure remains protected-Core-main-CI-only,
rejects local sources, and selects the legacy WEARTAK-373 candidate commit rather
than today's exact pin. It cannot provide local exact-pin verification unchanged;
do not spoof CI context or copy a Linux hash. A Linux runtime must
already contain a complete Linux Android/JDK/Git toolchain and authorized
dependencies; merely having Docker or Windows SDK files is insufficient.

`--sdk-aar` can reuse a matching platform-pinned AAR. Notices must still exist in
the source-pinned `.gradle\sdk\<commit>-<overlay>` directory; a bare AAR copy is
not enough. Neither the host SDK nor private dependencies are removed.

## Timing and verification

The build keeps Gradle daemon, local dependency/build caches and incremental
outputs; it never runs `clean`. Builds use existing offline dependencies with
SDK auto-download disabled; missing dependencies fail rather than install.
`--repeat 2` records first invocation and warm
no-change invocation separately. First invocation is **not necessarily cold**:
measure genuinely cold work only in a separate authorized clean cache, never
by wiping another workflow's cache. No speed claim is valid until a real APK
build completes.

Successful verification writes `.gradle\dev-lane\verified-build.json` with
source SHA, dirty flag, recorded production baseline, SDK/APK hashes, actual
package/version/ABI/signature, size and individual Gradle durations. The actual
manifest must be debuggable Dev, metadata must match, ABI must be the requested
single ABI, and both SDK notices must be packaged. Failed attempts remove the
old verification receipt, rather than presenting a stale APK as new success.
Dirty feature iteration is allowed; its receipt explicitly says `dirty: true`.
No device actions are performed.

## Aligning Dev with each production release

```powershell
.\ci\dev-lane.ps1 -Action Sync
.\ci\dev-lane.ps1 -Action Build -Repeat 2
```

`sync` reads the existing fixed [production rolling release](https://github.com/aegorsuch/weartak-wearos/releases/tag/TAK.gov-Forge-CI-CD-Pipeline-Release)
provenance, fetches **canonical TAK.gov main**, proves the published source is
on main, and fast-forwards the **existing** clean worktree to that exact source
SHA, not an in-flight MR or merely the latest main commit. Draft/prerelease flags
must both be explicitly false. Stale `target_commitish` and `published_at`
fields on the reused release are not source identity. It records
`.gradle\dev-lane\baseline.json`. Main may legitimately contain unreleased work.

Dirty/untracked work, divergent/ahead development commits, draft/unowned releases,
missing canonical ancestry or a changed worktree stop synchronization without
reset, rebase, stash, branch creation or force. Finish/preserve that feature work
first; use an authorized clean existing baseline worktree for exact alignment.
`build` without prior `sync` is usable feature iteration, explicitly recording
`production_baseline: null`, not falsely claiming release alignment.

Invoke `sync` then `build` after each canonical production publication. This
change supplies that callable mechanism, **not an automatic running service**.
Unattended invocation would need separately approved host scheduling and secure
secret provisioning. No new fork or TPC build is needed for subsequent feature
iterations.

## Release CI and rolling retention

Workflow rules suppress only `push` pipelines for non-default branches with
open MRs. MR pipelines and default-branch/tag/web/manual/scheduled/triggered/
child pipelines retain existing gates and protected cache policy.

The existing serialized publisher uploads/reuses and download-verifies the new
versioned production APK, confirms stable `TAK.gov Forge CI/CD Pipeline Release (<version>-p<IID>)`
metadata with `make_latest: true`, then queues the existing Market dispatch
before deleting only older
publisher-owned production/legacy APK IDs on the fixed rolling release.
Higher/equal pipeline IDs, unrelated assets (including any existing `Latest.apk`
alias), plugin APKs and other releases/tags are untouched. No alias is added.
Concurrent provenance/ownership changes stop cleanup; failed cleanup is explicit and
retryable without uploading again. Dispatch failure retains older APKs.
An accepted dispatch is **not a completed catalog refresh**: existing signed
Market catalogs and cached old URLs still require refresh under latest-only
retention.
Hourly refresh remains recovery if dispatch fails. Retention intentionally no
longer promises permanent download URLs for older rolling APKs.

## Separate public Dev and Release channels

The existing production tag remains
`TAK.gov-Forge-CI-CD-Pipeline-Release`, titled `TAK.gov Forge CI/CD Pipeline Release (<version>-p<IID>)`,
stable and eligible for GitHub's single native **Latest** badge.
Dev uses distinct fixed tag `WearTAK-Dev`, titled
`Latest Dev (<version>-b<UTC-build-id>)`, always a prerelease with
`make_latest: false`. GitHub supports one native Latest badge; the two channel
names are separate release entries, not two native badges.

After publication authorization and approved signing setup, choose a public
GitHub commit that is an ancestor of the build HEAD, then build all three Dev
ABIs against that same base and unchanged source:

```powershell
$base = "<public-ancestor-commit>"
.\ci\dev-lane.ps1 -Action Build -Abi arm64-v8a -SourceBase $base
.\ci\dev-lane.ps1 -Action Build -Abi x86_64 -SourceBase $base
.\ci\dev-lane.ps1 -Action Build -Abi armeabi-v7a -SourceBase $base
.\ci\dev-lane.ps1 -Action Publish
```

The helper invokes `ci\publish_dev_release.py --publish`; normal builds never
publish. Provision the fixed Dev tag separately, on already approved mirrored
source, only after publication is authorized. No empty/fake-ready entry is
created while no verified APK exists. Initial staging drafts are created only
after local APK re-verification, and become public only after uploaded bytes
pass download/hash verification.

`-SourceBase` (or Python `build --source-base <commit>`) captures a binary patch
from the public base to the exact tracked working tree, including unpublished
commits and uncommitted changes. All three builds must have identical source
patches, HEAD, SDK, signing and version metadata. Untracked files are rejected
for this publication mode because the patch cannot represent them; ordinary
local builds without `--source-base` remain available. Source changes during
the build or upload stop publication. The publisher verifies the base is
accessible through the approved personal GitHub mirror, uploads the patch with
the APKs, and verifies all downloads before promotion or retention. Clean builds
without a source patch remain supported when their exact source commit is public.
Dev does not require the base or build HEAD to be current main.
Review the patch for sensitive or unpublished third-party material before
authorizing a public Dev release.
The publisher never commits, pushes/mirrors source or substitutes a production
APK. It rechecks the approved SDK hash/notices, dedicated Dev certificate,
actual package/version/ABI and build receipt/APK hash before API writes.

Provide an authorized personal-repository credential explicitly through
`WEARTAK_PERSONAL_GITHUB_DEV_TOKEN`. A repository-scoped Contents-write token
is recommended, but minting a new token is not mandatory if an existing
authenticated local `gh` account already has approved access to this exact
repository. For an explicitly authorized invocation, capture that existing
credential transiently without printing it and restore the previous environment:

```powershell
$previous = [Environment]::GetEnvironmentVariable("WEARTAK_PERSONAL_GITHUB_DEV_TOKEN", "Process")
try {
    $env:WEARTAK_PERSONAL_GITHUB_DEV_TOKEN = (& gh auth token --hostname github.com)
    if ($LASTEXITCODE -ne 0 -or -not $env:WEARTAK_PERSONAL_GITHUB_DEV_TOKEN) {
        throw "Existing approved GitHub authentication unavailable."
    }
    .\ci\dev-lane.ps1 -Action Publish
} finally {
    [Environment]::SetEnvironmentVariable("WEARTAK_PERSONAL_GITHUB_DEV_TOKEN", $previous, "Process")
}
```

Do not print/store the token, change accounts silently, reuse protected CI
production credentials, override script policy, or interpret this example as
publication approval. See [GitHub CLI authentication](https://cli.github.com/manual/gh_auth_token).

Keep a single serialized publisher per channel; no scheduler/runner is installed.
Dev orders builds by recorded UTC build-start identity, preserves higher/equal
owned assets, and retains the newest verified APK for each ABI after all three
downloads and metadata readback succeed. Unrelated assets and production releases are untouched;
Dev never dispatches the production Market refresh. Receipts go to
`.gradle\dev-lane\published-dev.json`, separate from production publication.
