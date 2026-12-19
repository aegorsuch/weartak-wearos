# Rolling GitHub pipeline release

## Dev Market catalog

Debug builds default to the separately signed Dev catalog at
`https://aegorsuch.github.io/weartak-takwerx-market/catalog.json`. Its public
verification key is embedded in the debug build. Release builds retain their
existing catalog configuration. Build-time `WEARTAK_MARKET_CATALOG_URL` and
`WEARTAK_MARKET_CATALOG_PUBLIC_KEY` (or corresponding Gradle properties) override
the default as a pair.

## Immutable plugin SDK source

The SDK builder accepts credential-free HTTPS sources on `github.com` or the
exact TAK.gov SDK URL `https://git.tak.gov/weartak-plugins/weartak-plugin-sdk.git`.
GitHub fetches remain unauthenticated. TAK.gov fetches use only
the current job's ephemeral `CI_JOB_TOKEN`, passed to Git as HTTP Basic
authentication for `gitlab-ci-token` through process environment configuration;
the token is not put in a remote URL, command argument, file or log. The source
SDK project must permit repository reads by the WearOS core job token. For a
private source project, allowlist only the WearOS core project with repository
read permission. For an internal project, GitLab may permit reads outside the
allowlist unless repository visibility is restricted; verify access with an
actual core CI job token before pinning. Do not disable the allowlist or grant
write access for this build. See
[GitLab CI/CD job token access rules](https://docs.gitlab.com/ci/jobs/ci_job_token/).

The builder removes `CI_JOB_TOKEN` and temporary Git auth configuration before
running the SDK Gradle build. Do not substitute a personal access token for a
CI job token. For local builds, first obtain an authorized Git checkout of the
[SDK repository](https://git.tak.gov/weartak-plugins/weartak-plugin-sdk) using
your normal Git credential helper; never put credentials in the repository URL.
Then run `python ci/build_plugin_sdk.py --local-source <checkout-path>`. The
builder fetches the pinned commit from that local Git repository without
credentials and independently verifies its commit, tree, overlay and final AAR
hash. The local-source option is unavailable in CI. The current pin has a
verified Linux combined AAR hash; Windows builds fail closed until an
independently verified Windows hash is added.
The branch-scoped `verify_tak_sdk_source_access` job tests core CI repository
read access against the expected immutable SDK commit/tree without building or
logging credentials.

The manual `compute_combined_plugin_sdk_checksum` job is scoped to the HAIL
extraction branch. It builds the pinned SDK source plus the core overlay, applies
the Linux AAR mode normalization, and prints the resulting release AAR SHA-256
with source/tree/overlay provenance. It declares no CI artifacts and does not
publish the AAR. `--checksum-only` skips only the final expected-hash comparison
to produce a candidate digest; after review, pin the digest before normal
`ci/build_plugin_sdk.sh` and Gradle `verifyPluginSdk` can consume that platform's
AAR. Normal Linux builds now verify against the pinned digest.

On Linux, the builders normalize supported AAR ZIP file modes from `0600` to
`0644` after the SDK build, without changing file contents or process umask.
Unsupported ZIP structures fail closed. The pinned full AAR SHA-256 is still
checked afterward; normalization does not accept a different artifact.

Host AAR verification runs with the launcher's JDK 17 and shell tools, not
Python. It checks the Linux SDK AAR against the manifest hash, rejects class
duplicates within either AAR and across the pair, and writes the host
`classes.jar` SHA-256 to `verified-classes.sha256`.

## Host and plugin version synchronization

Plugin CI codes use `baseVersionCode` from
[`wear-version.properties`](../wear-version.properties):
`baseVersionCode * 10000 + CI_PIPELINE_IID`. Each plugin
uses its own project IID, **1..9999**, never the host IID. Base codes **1..209999**
reserve the entire IID range below Android's `2100000000` maximum. Reject IID
10000; do not wrap, truncate or reset it. Before a project exhausts its IID
range, a separate reviewed version-code scheme migration is required.

### Protected-main fan-out and consumer contract

`wear_version_fan_out` runs only on protected canonical project **6739** `main`
**push** pipelines where this manifest changed, after existing build, publication
and draft stages succeed. Branches, MRs, tags, web/API/scheduled/downstream
pipelines and ordinary main code changes cannot fan out. The script rechecks
identity, checkout, ancestral comparison, manifest change and version bounds.
Its 12 independent matrix jobs POST
`/api/v4/projects/<target-id>/trigger/pipeline` using their ephemeral
`CI_JOB_TOKEN`, creating native linked multi-project pipelines. No PAT or
pipeline-trigger token is used. Each job targets exactly one approved ref:

| Plugin | Project ID | Ref |
| --- | --- | --- |
| OpenVPN | 7025 | `main` |
| Aster | 6988 | `main` |
| Lattice | 6952 | `main` |
| Nearby Drop | 6948 | `main` |
| TAK-CAD | 6942 | `main` |
| goTenna | 6941 | `main` |
| MOPP | 6933 | `main` |
| LACE | 6912 | `main` |
| Sextant | 6910 | `main` |
| Edge Scout | 6890 | `master` |
| Ditto | 6786 | `aegorsuch-weartak-313-ditto-plugin-extraction` |
| Somewear | 6737 | `main` |

Forwarded variables:

| Variable | Meaning |
| --- | --- |
| `WEARTAK_VERSION_NAME` | Manifest `versionName` |
| `WEARTAK_BASE_VERSION_CODE` | Manifest `baseVersionCode` |
| `WEARTAK_VERSION_SOURCE_PROJECT_ID` | Exactly `6739` |
| `WEARTAK_VERSION_SOURCE_SHA` | Exact full host commit SHA, not floating `main` |
| `WEARTAK_VERSION_ATTESTATION` | Short-lived GitLab-signed OIDC ID token |

Forwarded variables and `CI_PIPELINE_SOURCE=pipeline` alone are **not**
upstream authentication. The host JWT proves a protected-main host job; it
does **not** uniquely bind that job to a particular downstream pipeline.
Before building/signing, consumers must authenticate
`GET https://git.tak.gov/api/v4/job` with their **own** `CI_JOB_TOKEN` in the
`JOB-TOKEN` header. Require the returned `pipeline.source` to equal `pipeline`,
the pipeline's project ID to equal the expected consumer project, matching job
and pipeline refs, and a branch rather than a tag. Do not substitute forwarded
variables or unverified environment values for this server-returned identity.
Missing fields or an unavailable endpoint must fail closed.

Consumers must also verify from job-token-authorized GitLab branch metadata
that this actual target ref is both **protected** and the project's **default
branch**, and matches its approved ref above. The job endpoint alone does not
establish branch protection/default status. The approved Ditto extraction ref
must remain blocked from signing if it does not satisfy this gate; reconciling
that ref with the protected-default-branch requirement needs separate review,
not an implicit exception or a host-side ref change.

Together with the exclusive external-initiator allowlist below, consumers must
verify the
attestation's **RS256 signature** with GitLab's trusted JWKS, `iss` exactly
`https://git.tak.gov`, `aud` exactly
`https://git.tak.gov/weartak/version-sync`, and required `exp`, `nbf`, `iat`.
Require signed `project_id`/`job_project_id=6739`, matching
`project_path`/`job_project_path=core/weartak-core/wearos-tak-civ`,
`ref=main`, `ref_type=branch`, `ref_path=refs/heads/main`,
`ref_protected=true`, `pipeline_source=push`, and
`sha=WEARTAK_VERSION_SOURCE_SHA`. Do not trust decoded-but-unverified claims or
token-supplied key URLs. Missing/invalid/expired claims must fail closed, never
fall back to an unsigned/default version for a triggered release.

Then fetch
`GET https://git.tak.gov/api/v4/projects/6739/repository/files/wear-version.properties/raw?ref=<verified-source-sha>`
using the **consumer's own** job token, parse strictly, compare both manifest
values to the forwarded values, and validate base/IID bounds before Gradle.
Do not pass the host job token downstream. This authenticates a host version
release request, not plugin source compatibility; existing tests, signing,
release and destination/ref gates remain required.

The trigger job declares `id_tokens` and `timeout: 1h`, setting token lifetime
to one hour. Validate early in the downstream pipeline; long queue delays or
retries after expiry must fail, requiring a newly authorized upstream job.
Keep tokens out of logs, artifacts and shell tracing. The ID token is sent
only in the downstream trigger POST body; the host helper does not write it
to disk, commit it or publish it as an artifact. This is **not zero-persistence**:
GitLab may retain the assertion in downstream pipeline metadata until normal
retention cleanup; this contract permits that retention. Restrict pipeline
visibility to authorized members. Retention does not extend the token's
one-hour validity: consumers must fail closed on expiry, even while metadata
remains available. The token can be replayed until expiry;
neither the JWT nor the job endpoint by itself proves a unique upstream-to-
downstream relationship. Consumers must retain their normal stale-release/
serialization safeguards, and signing must remain blocked until the external
initiator restrictions and a live host trigger are verified.
Matrix jobs do not wait for downstream completion: success means creation,
not successful plugin builds. Inspect linked downstream status separately.
No automatic trigger retry is configured; on an ambiguous timeout inspect the
pipeline graph before retrying that target to avoid duplicate builds.

### External setup blockers (not configured by this change)

Maintainers must review these prerequisites before enabling production use:

- Verify the host manifest and version-sync implementation have landed on
  canonical project **6739** protected **main**. A local host commit or branch
  pipeline is not activation evidence; consumers must verify the exact signed
  source SHA and pinned manifest from canonical main.
- In **each target's Settings > CI/CD > Job token permissions**, explicitly add
  host project **6739** as its **only external project initiator**. The target's
  own inherent project entry is not an external initiator. Verify the complete
  project allowlist and **all group-level allowlist entries**: no other external
  project or group may provide an alternate initiation path. Keep inbound
  allowlist enforcement enabled; do not allow every project or rely on a
  permissive public/internal-project setting. This requires review of effective
  permissions, not merely finding project 6739 in a partial list.
  The triggering user must also have permission
  to create target pipelines, supply pipeline variables (currently Developer
  minimum on all 12), and run the chosen protected ref/release jobs. Allowlisting
  does not grant those user permissions.
- In host project **6739**, permit each consumer's inbound job token to read
  the pinned manifest. Restrict any fine-grained permissions to the necessary
  repository-read and pipeline-trigger operations supported by the instance.
- Land consumer validation and downstream pipeline/release rules before host
  activation; verify the consumer's own `/api/v4/job` response, protected default
  target branch metadata, and the signed host claims/SHA before allowing any
  signing. Targets must admit authenticated `pipeline` source builds on the
  exact approved refs without weakening protected signing/publication rules.
- **Do not enable or claim downstream signing is enabled** until every target's
  exclusive external-initiator policy (including absence of alternate group
  entries), effective user/ref permissions, and a live authorized host trigger
  with successful consumer provenance validation have been verified.

Read-only inspection on 2026-11-16 found protected host `main`, self-only
direct project allowlists on all 12 targets, and host inbound project entries
`6739`, `6786`, `7025`. Target group allowlists/enforcement and effective user
permissions still require maintainer review; a missing direct entry alone is
not proof that no inherited/group access exists. No allowlists, permissions,
protection or project settings were changed.

TAK.gov reports GitLab **19.5.3**. Public discovery at
[`/.well-known/openid-configuration`](https://git.tak.gov/.well-known/openid-configuration)
reports issuer `https://git.tak.gov` and
[`/oauth/discovery/keys`](https://git.tak.gov/oauth/discovery/keys), with RSA
RS256 keys. This verifies discovery/key availability and documented feature
support, not successful job-token authorization or issuance of a live CI ID
token. An authorized protected-main pipeline remains the end-to-end gate;
no pipeline was created to test it.

References: [job-token allowlists and user permissions](https://docs.gitlab.com/ci/jobs/ci_job_token/),
[native API downstream pipelines](https://docs.gitlab.com/ci/pipelines/downstream_pipelines/#trigger-a-multi-project-pipeline-by-using-the-api),
[GitLab ID-token claims](https://docs.gitlab.com/ci/secrets/id_token_authentication/).

## Immutable plugin SDK source

Run `python ci/build_plugin_sdk.py` before host Gradle. `ci/plugin-sdk.json`
pins upstream source commit/tree, the additive transport-v1 overlay, and the
combined release AAR SHA-256. SDK revision `35b294158c60ab455eb27ad7e69407efc6a6affc`
introduced the shared Ditto contracts. This composite retains the
canonical APIs and notices, with 17 frozen
transport source/AIDL/test files added. The repository includes the overlay-only
ZIP and per-file inventory under `ci/plugin-sdk-transport/`; both are independently
SHA-256 pinned. The helpers verify the ZIP inventory and every added source,
reject canonical-file replacement and unexpected untracked sources, then build.
Exact artifact hashes are platform-specific and recorded in `ci/plugin-sdk.json`.
Qualification uses Temurin 17, Android API/build-tools 34, and Gradle 8.10.2.
Generated `AndroidManifest.xml` newlines can differ between Windows and Linux;
API-equivalent bytes are not a substitute for an independently verified platform hash.
If a platform hash is absent, the SDK helper and host Gradle fail closed; do not
reuse a hash from another source revision or platform.
Neither old canonical-only nor old
transport-only AAR hashes are accepted. The helpers and host select the exact hash for their
verified platform, not an unrestricted allowlist. Other platforms fail closed
until independently verified.
The helpers restore tracked files directly from Git blobs (including paths with
explicit newline attributes), build using
JDK 17/Android SDK 34 and fails on a hash mismatch. Android CI jobs run the same
pin through `sh ci/build_plugin_sdk.sh` before testing, lint or signing; the
Android launcher has Git/jq but no Python. Both helpers enforce the configured
repository identity, exact commit/tree, neutral checkout and final AAR hash.
Source and outputs stay under ignored
`.gradle/sdk/<12-character-source-prefix>-<12-character-overlay-prefix>`, outside host `clean`; the complete
commit, tree and overlay identities are still checked. The short directory avoids Windows AIDL
path limits. No SDK publisher is required.
Host defaults to that verified source-build location, never the legacy bundled
AAR. An explicit local `-PweartakPluginSdkAar=<absolute-path>` override remains
available for integration validation. Neither SDK build nor override grants
signing, distribution or third-party license rights.
Host APKs include the pinned SDK GPL license and additional permission unchanged
under `assets/licenses/weartak-plugin-sdk/`. The pinned source commit plus pinned
overlay identify the corresponding combined SDK source; ensure both are accessible
to recipients before distributing a dependent binary. These notices do not
relicense host or third-party material, or authorize distribution of this snapshot.

### Authenticated local host identity

Plugins query `IWearTakPluginControl.getDeviceStatus()` off their main thread,
using the authenticated control supplied during initialization. Its telemetry
includes `KEY_TAK_UID` (`takUid`) when Core's local TAK identity is available,
and `KEY_CALLSIGN` (`callsign`) when configured. This works offline and does not
require outbound CoT traffic. Missing keys mean unsupported or unavailable;
an empty callsign must not be replaced with an invented identity.

The TAK UID is distinct from `PluginInitParcel.hostUid` (Android Binder UID).
It is scoped to Core's signing/user/device context, not a permanent identifier.
Existing authenticated `onHostSettingsChanged` callbacks can trigger a serialized,
off-Binder requery when callsign changes. Discard identity and stale query results
on binding loss; reacquire on rebind. Callbacks are best-effort, and this interface
does not provide a peer roster or a live UID-reassignment subscription.

### Managed chat ingress

The managed `chat_service_enabled` restriction now applies to the saved chat
service preference. Explicit `true` or `false` overrides the saved value;
an absent restriction preserves the saved value (enabled by default).
Transport chat ingress still requires the negotiated `CHAT_UTF8` capability,
plain nonblank UTF-8 text, sender UID/callsign and recipient UID. The broadcast
recipient is exactly `All Chat Rooms`. This chat-setting repair is separate
from the additive device-status identity key.

## Protected ARM64 qualification

`arm64_qualification` is an optional manual job in protected canonical `main`
push pipelines. It uses the established release signing certificate but builds
only `arm64-v8a`, verifies the signature and ABI contents, and retains the APK,
checksum, and Gradle metadata as developer-only artifacts for seven days. It
has no publication dependency and is not included in the GitHub release
publisher. Do not publish or install qualification artifacts.

The `weartakArm64Qualification` Gradle property is fail-closed: it accepts only
the explicit `:app:assembleRelease` task, optionally preceded by
`:app:clean`; all other task combinations and ABI overrides are rejected.
Ordinary release builds still package only `armeabi-v7a`; debug emulator ABI
options and official release behavior are unchanged.

## Host full-lint quality gate

`wear_version_check` validates the root `wear-version.properties` against the
pipeline's base revision. Update that file for host version changes: a higher
`versionName` requires a higher `baseVersionCode`, and neither may decrease.
Gradle and changelog verification both read the manifest. To check a proposed
edit locally, run `python ci/wear_version.py validate --base HEAD` before committing.

`host_lint_debug` runs full `:app:lintDebug` in merge-request, branch and tag pipelines.
It uses the shared ephemeral Artifactory credential bootstrap, like other Android jobs.
Lint errors fail the job; warnings remain visible but are not promoted to errors.
No baseline or check-ID filter is used. Lint reports are
retained for 14 days, including on failure. The job uses the existing Android
launcher image and bounded workers/in-process Kotlin compilation, without release
signing, device installation or publication. Existing release/publication jobs
still wait for the test stage on their authorized main/tag pipelines. Run
`:app:testDebugUnitTest :app:assembleDebug` separately when validating code changes;
this new gate does not change the project's existing unit-test policy.

## Manual AGP resolution diagnostic

`agp_resolution_diagnostic` is an optional, nonblocking manual job using the
same Gradle launcher image tag as release builds. It has no artifact dependencies,
does not recreate signing files, and runs only bounded Google Maven POM requests
and Gradle `help --info --stacktrace`, not assembly, signing, or publication.
It does not print routing tables, DNS configuration, proxy environment variables,
HTTP headers, or response bodies. Review diagnostic logs before sharing them.

Run this job only in an already-authorized pipeline; do not create or retry a
release pipeline for diagnostics, since normal pipeline publication rules still
apply. The job reports its source SHA. Compare runner/image/network context with
the failing job; a matching image tag alone does not establish a matching digest.
No automatic retry or dependency downgrade is configured. Repository routing now
uses the credential-gated TAK Artifactory configuration described below.

AGP `8.13.2` and all build configuration files were identical between successful
`c48ba2544d25c7419c2832d4089efa20a35e2700` (job `7666745`) and failed
`dd55f2197d6353fdc1091ba95440139faf310542` (job `7670484`). Both public POMs
were reachable from the investigation workstation, which does not establish
runner reachability. Curl reports HTTP status and connection errors; Gradle
output distinguishes Java-side resolution failures. Successful POM requests
alone do not prove all transitive artifacts are reachable.

## AGP resolution fix

The diagnostic added in GitLab MR !558 showed Google POM probes returning HTTP
200 while Gradle reported Maven Central HTTP 429. An unmerged Google-exclusive
routing experiment resolved the Android plugin marker but then encountered a
KSP marker HTTP 429; that experiment is not the production fix. Shared NAT or
Gradle's general fallback behavior was not established by this evidence.

Platform MR !559, merged as `517190128091a1bd89629d9d88602a93faac4881`,
changed only `settings.gradle`. It puts the approved repository
`https://artifacts.tak.gov/artifactory/maven-release` first for both plugin and
dependency resolution when both a username and password are available:

- Username: `ARTIFACTORY_CONSUME_USER`, then `ARTIFACTORY_USER`, then `TAK_USERNAME`.
- Password: `ARTIFACTORY_CONSUME_PASSWORD`, then `ARTIFACTORY_PASSWORD`, then `TAK_PASSWORD`.

Username and password fallbacks are evaluated independently. Never log their
values. Blank aliases are skipped. Gradle CI jobs now extend
`.artifactory_credentials`, using the approved
`devsecops/gitlab-ci-common` `/template/artifactory_token_service.yml`
token exchange. The template's global `before_script` is explicitly cleared;
only Gradle jobs request a token. Release signing setup preserves the credential
bootstrap through `!reference` before its existing keystore checks.
Launcher-image jobs use `.artifactory_service_create_token_no_depends_bash`,
matching canonical LACE `1772e1bd`: the launcher already contains the required
tools, so they must not invoke the generic template's apt package installation.
Robolectric's separate Android runtime resolver receives the same approved
repository and credentials when both are available; no static credentials
or token values are committed or printed.

`android_host_regression` runs debug assembly and focused host/plugin regression
tests on merge requests and main pushes without production signing setup.
Main release jobs still wait for successful test-stage jobs. Existing release
lint checks remain enabled. Full `lintDebug` is not a new blocking gate: the
current host has an existing backlog (221 errors at this migration), including
untouched permission checks and missing translations; do not suppress those
findings or generate a mass baseline to ship an unrelated change.

Settings print `takArtifactory for plugins: enabled` or
`takArtifactory for plugins: disabled (no credentials in environment)`.
Without both credentials, the Artifactory repository is omitted.
Remaining plugin repositories are filtered Google (`com.android.*`,
`com.google.*`, `androidx.*`), Plugin Portal, then Maven Central; dependencies
retain Google, Maven Central and the existing local `libs` repository.

AGP `8.13.2`, Gradle `8.14.5`, CI JDK `17.0.2`, launcher image tag
`17-2.6.2` and production signing configuration were not changed by this fix.
[Main pipeline 1817472](https://git.tak.gov/core/weartak-core/wearos-tak-civ/-/pipelines/1817472)
on the merge commit succeeded:
[release job 7673187](https://git.tak.gov/core/weartak-core/wearos-tak-civ/-/jobs/7673187)
verified the production signature for `WearTAK-5.8.0.3-p454.apk`, and
[publisher job 7673188](https://git.tak.gov/core/weartak-core/wearos-tak-civ/-/jobs/7673188)
updated the existing personal GitHub rolling release. Matching image tags alone
do not prove matching image digests or runner network/cache conditions.

## Release container memory

Release job `7675487` on naming-fix merge `e7585a2a` failed with Kubernetes
`OOMKilled` / exit `137` after compilation and release optimization tasks.
The runner reported an `8Gi` container limit; the repository specified a
`4096m` Gradle heap, as in successful p454. Those limits are not equivalent:
the container also holds JVM native memory, Kotlin compilation and build workers.
The trace provides no peak-memory measurement or proof of which process caused
the kill. This was not an AGP resolution failure or a Java heap exception.

The shared release command now caps Gradle workers at two and uses
`-Pkotlin.compiler.execution.strategy=in-process`, so Kotlin shares the existing
Gradle heap instead of starting a separate compiler daemon. The `4Gi` heap and
`8Gi` container limit remain unchanged, as do release minification, resource
shrinking, signing and publication gates. These are CI-only execution controls;
local build defaults are unchanged. A successful production pipeline is still
required to validate this memory mitigation; configuration checks cannot prove
peak RSS fits the runner limit. If another kill occurs, obtain container
peak-memory/OOM metrics before choosing further limits or requesting more memory.

## Rolling release behavior

### Review-only changelog drafts

After a protected canonical `main` push successfully builds, verifies and
publishes its signed APK, `changelog_draft` produces a developer-restricted
`changelog-drafts/p<IID>.md` job artifact, retained for 30 days like the APK.
Find it through the pipeline's **changelog_draft** job artifacts. Download
drafts before expiry if longer retention is needed. No notification or approval
UI is created, and no new service, AI model or credential is required.

The draft includes the exact APK version/code, pipeline link, source SHA,
previous published release SHA, complete comparison link, and oldest-first
commit links (first 100, with full range always linked). Its candidate sentence
names changed file areas, not inferred behavior: a human must inspect evidence,
write/review a concise behavior summary and explicitly approve it before anyone
appends it to README. Raw commit messages, diffs, compatibility values and
signing configuration are not copied into drafts.

Each candidate entry includes a **Download APK** link to the exact versioned
public GitHub release asset, using the confirmed asset name from publication.
TAK.gov pipeline, comparison and commit links remain separate provenance.
No mutable latest-build URL or authenticated, expiring GitLab artifact URL is
used for the download. The rolling release retains older APK assets while
existing signed Market catalogs may still refer to their exact URLs.
This does not change artifact retention or create additional releases.
Before approving a draft, check that its exact asset still exists in the rolling
release. Refresh README links labeled current APK to the verified current asset
and identify its build explicitly; those links do not deliver historical builds.
The draft generator does not rewrite existing README entries or query live release
state, so an old receipt alone cannot establish that its download remains available.

Draft entries use `(Posted DDHHMMZ MON YY)`, for example
`(Posted 051548Z NOV 26)`. The timestamp is the verified APK asset's
`created_at` from publication readback, in UTC, truncated to minute precision;
the receipt also records asset ID/name and the original timestamp. It is not
the rolling release container's original publication date, upload update time,
pipeline completion time or a local clock estimate. Retries reuse the same
asset creation timestamp. Missing/invalid asset timestamps fail only the draft
job, never an otherwise valid APK publication. Historical entries stay undated
unless their actual asset timestamps are verified and the edit is approved.

The publisher records the prior source in its existing release provenance and
a restricted same-pipeline receipt only after publication readback succeeds.
Retries retain that baseline and overwrite the same per-build draft path,
rather than accumulating duplicate entries. An older/superseded pipeline gets
no receipt or draft. Missing previous provenance, mismatched source/version,
incomplete history or invalid artifacts fail the draft job explicitly; they do
not undo or prevent an otherwise valid publication. Retry the draft job after
restoring its required inputs; never invent a baseline.

Main pushes changing only root `README.md` and/or `ci/README.md` (including
merges of approved changelog entries) skip signing, assembly, APK publication
and draft generation. After tests succeed, the serialized publisher still
synchronizes personal GitHub `main` to the exact canonical source SHA using
the existing non-force ancestry/readback safeguards. README changes therefore
reach the GitHub source mirror without replacing the rolling APK release.
No release body, assets or tags are modified by this source-only path.
All other paths, including other Markdown, license, CI and packaging changes,
retain normal release behavior. Exact before/source ancestry and full history
are required; an initial all-zero before SHA remains release-eligible. Official
tag and manual signed-trial behavior is unchanged. No job rewrites README,
creates a commit or automatically approves a draft.

WearOS base version is `5.9.0`, base code `590`. CI retains the existing
`590 * 10000 + CI_PIPELINE_IID` code and `5.9.0-p<IID>+<sha>` name convention;
this increases codes above the previous `584` base without changing signing or
the fixed rolling-release URL.

Successful **protected `main` push pipelines** from
`git.tak.gov/core/weartak-core/wearos-tak-civ` publish the final production-signed
`main_release` APK only to the fixed public personal GitHub repository
[`aegorsuch/weartak-wearos`](https://github.com/aegorsuch/weartak-wearos). The visible title is
**TAK.gov Forge CI/CD Pipeline Release (<version>)**, e.g.
`TAK.gov Forge CI/CD Pipeline Release (5.8.0.3-p105)`, where `<version>` is the APK
versionName without its `+<sha>` build metadata. The APK is attached as
`WearTAK-<version>.apk`. The release tag is
`TAK.gov-Forge-CI-CD-Pipeline-Release` (git tags cannot contain spaces or `/`).

By project policy, `main` builds are stable: this release uses
`prerelease=false`, not a prerelease. This classification is an explicit project
decision, not an implication of using Android's release signing/build variant.
The actual APK versionName/versionCode, canonical source SHA, pipeline ID/IID,
pipeline URL, and APK SHA256 appear in the release body. The rolling release
does not take over GitHub's "Latest" designation from other numbered releases.
Official `v...` pipelines and all existing numbered/stable releases remain unchanged.
The pipeline does not publish to, update, or delete historical company Releases or tags.

## Administrator setup

1. Protect canonical GitLab `main` and restrict who may push/merge, edit pipeline
   configuration, use protected runners, or override pipeline variables.
2. Verify the fixed tag `TAK.gov-Forge-CI-CD-Pipeline-Release` in
   `aegorsuch/weartak-wearos` remains on an existing mirrored commit. (It replaced
   the original `wearos-development` anchor, whose release is no longer updated.)
   Do not move the tag on each build. The publisher checks that it exists before
   creating a release, never pushes commits, and has no tag-management calls.
   The mirror was behind canonical `gov/develop` at inspection, so a GitLab
   source SHA must **not** be used as an unverified GitHub `target_commitish`.
   The fixed tag is only an anchor; the APK's authoritative source SHA is in the
   release metadata. GitHub's automatic source archives refer to the fixed anchor,
   not necessarily the APK source. The job uploads **only the signed APK**, never
   custom source bundles, logs, checksums as assets, signing files, or credentials.
3. Create a fine-grained GitHub token scoped **only** to `weartak-wearos` with
   **Contents: read and write** (metadata read is implicit), an appropriate expiry,
   and organization approval/SSO authorization if required. No administration,
   workflows, issues, or other repository permissions are needed. Restrict the
   token owner to this automation as appropriate. Do not copy local `gh`/`glab`
   credentials or reuse a broad personal token.
4. Add `WEARTAK_PERSONAL_GITHUB_TOKEN` to the canonical GitLab project's CI/CD variables as
   **masked**, **protected**, and hidden if supported; disable variable expansion.
   Make it available to the publish job's environment scope. Never place it in YAML,
   repository files, logs, or artifacts. Rotate it according to organization policy.
5. Allow the existing runner to pull `python:3.12-bookworm` (Git is needed for
   source synchronization; Python uses only its standard library), and allow HTTPS
   to `api.github.com`, `uploads.github.com`, and
   GitHub's signed release-asset storage endpoints. The Android build continues
   using the existing TAK Gradle launcher and production-certificate verification.
6. Review/approve and merge these changes through the normal ticket process.
   A subsequent authorized protected `main` push will run publication. Do not
   trigger a pipeline or publish manually merely to complete setup.

Missing variables, missing anchor tag, invalid artifacts, denied API access, and
verification failures fail the publish job with actionable diagnostics. The build's
signed APK remains available as a GitLab artifact for 30 days even when publication
fails. An unprotected pipeline is intentionally excluded from publication by rules,
not reported as a successful upload. The script also enforces the source gates.

## Personal destination and source synchronization

### Immediate Market catalog refresh

After verifying the uploaded stable APK and published release and saving the
publication receipt, the publisher requests a Market
catalog refresh on `aegorsuch/weartak-wearos` `main`. It does not notify for
source-only synchronization, draft generation, superseded pipelines, or failed
publication. Dispatch queues the existing GitHub Actions workflow; it does not
mean catalog deployment has completed. Hourly refresh remains the recovery path.

Create a separate [fine-grained token](https://github.com/settings/personal-access-tokens/new)
restricted to `aegorsuch/weartak-wearos`, with **Actions: read and write** only
(plus implicit metadata read). Do not broaden or reuse the source-publishing
token or local CLI credentials. Store it as `MARKET_CATALOG_DISPATCH_TOKEN` in
the [canonical project's CI/CD variables](https://git.tak.gov/core/weartak-core/wearos-tak-civ/-/settings/ci_cd):
masked, protected, hidden if supported, with expansion disabled and scope matching
the publish job. Provision it before merging this hook.

Missing credentials, transport failures, denied access, redirects, or any result
other than HTTP 204 fail the publish job explicitly **after** the verified APK
is published; the release is not rolled back. Retry the latest authorized
publisher job to reverify the same APK and request refresh without uploading it
again, or [run the catalog workflow manually](https://github.com/aegorsuch/weartak-wearos/actions/workflows/publish-market-catalog.yml).
No APKs are installed automatically. Catalog membership, HTTPS, signature,
package, signer, checksum, and host compatibility checks remain unchanged.

### Source synchronization

`publish_personal_github_main` is the only publisher job. It uses the protected
canonical `main` push gate, waits for all earlier stages, downloads the same-pipeline
`main_release` artifact, and is noninterruptible. It keeps the existing
`wearos-github-development` resource group so in-flight publishers stay serialized
during cutover. No second Android build, signer, company-repository write, or
company token is used. Historical company Releases and tags remain untouched.

The only destination is the active **public** `aegorsuch/weartak-wearos`. The
fixed rolling anchor was provisioned at
`2a7f47f707d3b9419f27f0036caa3cb8024f1f3b`, verified as canonical public `main`
ancestry. The publisher never creates or moves tags. A tag alone is not a GitHub
release or an APK upload.

Before personal artifact publication, the job verifies its checkout is the exact
pipeline source SHA, inspects and fetches the existing personal `main`, requires
it to be an ancestor of that source, pushes **only** that commit to `main`
without force, tag following, submodule pushes or deletions, then verifies the
remote SHA. If the pipeline source is instead an ancestor of personal `main`,
the job verifies that tip again and returns `superseded`, without pushing or
changing release assets, body or tags. This also covers a mirror advanced before
its newer APK has been published. Missing/divergent state or a tip change detected
during fetch/readback fails closed; the normal non-force push also rejects
non-fast-forward races. Git failures report only a fixed step name and exit code,
never raw stderr, command credentials or transport details.
This is not a lock against external writers and never adopts unrelated work or
rewrites history. A newer owned
release skips an older pipeline before source synchronization. Complete canonical
history (`GIT_DEPTH=0`) and `python:3.12-bookworm` (includes Git) support this check.
Git authentication is restricted to the fixed repository through the child
process environment, never command arguments, credential files/helpers or logs;
redirects, inherited credential helpers and repository hooks are disabled.

Ongoing automatic source synchronization covers **main only**, at each natural
protected canonical main publication. The initial public `master` and 70
canonical/company-matching historical tags are preserved, not automatically
rewritten or expanded to private/agent branches. The fixed release tag stays
unchanged; automatic GitHub source archives still refer to its old anchor.
An upload failure may leave source advanced while the previous usable APK remains;
the source SHA in each APK's verified release metadata is authoritative.

Use a fine-grained token owned by `aegorsuch`, scoped only to
`weartak-wearos`, with **Contents: read and write** (implicit Metadata read).
Do not use a company token, another personal repository's token, or a local
`gh` credential. In the canonical project's
[Settings > CI/CD > Variables](https://git.tak.gov/core/weartak-core/wearos-tak-civ/-/settings/ci_cd),
add `WEARTAK_PERSONAL_GITHUB_TOKEN`: protected, masked, hidden when supported,
environment scope `*`, expansion disabled. Canonical `main` must be protected.
No agent needs to inspect, copy or print its value. GitHub may require additional
workflow permission for a future source commit that changes `.github/workflows`;
the Contents-only token must fail rather than silently expanding access.

The release uses the same version/tag/title, stable/non-Latest status,
production-verified APK, checksum, canonical source/pipeline provenance,
download verification, ownership, manual-note preservation, retry and retention
rules below. Repository/variable setup alone does **not** prove activation:
acceptance requires a subsequent normally merged, naturally signed pipeline to
succeed and the personal release APK checksum/source metadata to match the
verified GitLab artifact and pipeline.

## Ordering and safe retention

The final `publish` stage waits for **all** earlier jobs to succeed; it downloads
artifacts only from this pipeline's `main_release`. That job verifies the
production signing certificate, then writes `verified-apk.sha256`. The publisher
requires exactly one APK matching this checksum and Gradle release metadata.
The checksum and metadata are GitLab-only provenance, not additional GitHub assets.

GitLab's `wearos-github-development` resource group serializes all updates from
this project regardless of pipeline ordering. Keep this as the **only writer**
to the rolling release; do not run the script elsewhere or edit its ownership
marker manually. The release's project ID and pipeline IID prevent an older
pipeline (including retries) from replacing a successfully published newer one.
Reusing a pipeline IID with different bytes/source fails rather than overwriting.
This is not a cross-project/distributed lock against other writers.

Generated release prose is bounded by hidden
`weartak-release-managed:start` / `weartak-release-managed:end` comments.
Manual notes before or after that block are preserved byte-for-byte; keep notes
outside it and do not edit its provenance marker or boundaries. Existing unbounded
releases migrate only an exact recognized historical generated block. Otherwise
only the ownership marker is replaced by a new managed block and all unknown
prose is retained, even if it resembles old generated text. Missing, duplicate or
misordered boundaries fail before upload. The complete updated body,
including retained notes, must match the API readback.
This prevents automated overwrites of existing notes, not concurrent editing by
another writer during a publish; retain the single-writer restriction above.

The first release is created as a draft. Each APK receives a unique `WearTAK-<version>.apk`
name (the pipeline IID is part of `<version>`), is uploaded alongside the previous APK, then is downloaded using the
authenticated asset API and checked for exact size and SHA256. Only after that
does the job publish/update the release metadata and confirm it by reading it back.
Older assets remain on the rolling release because a previously signed Market
catalog may still reference their exact URLs. Storage grows with releases; do not
resume automated cleanup until legacy catalog references and rollback needs are
explicitly retired. Other releases, tags, unrelated assets, and future-pipeline
assets are untouched. A failure before replacement verification leaves previous
usable assets in place; a failed first upload may leave a draft. Retrying the
same job reuses and re-verifies a matching existing upload. GitHub updates are
not transactional: a lost response may leave a new asset or updated metadata.

If an upload is incomplete/corrupt, the retry fails safely rather than deleting it
blindly. An authorized administrator must inspect/remove **only that pipeline's
failed asset**, then retry. Do not remove the previous usable APK, other assets,
the tag, or release ownership metadata. A human-created release on the reserved tag
without the expected ownership marker is refused, not silently adopted.

## Local validation

Run from the repository root with Python 3.12:

```text
python -m unittest discover -s ci/tests -v
```

Tests use in-memory mocked GitHub responses/fixtures, never a token or real uploads.
They cover source/configuration gates, artifact integrity, initial stable publication,
ordering, repeat retries, ownership and retention boundaries, API/verification failures,
pagination, and stripping authorization on storage redirects. These checks do not
prove runner registry/network access, protected-variable delivery, token authorization,
or real GitHub upload behavior. Those remain end-to-end acceptance checks after
separate approval and administrator setup. No Android build is needed for CI-only tests.

## Manual release-testing checklist

The GitLab publisher does not start the release-testing workflow or send a
`repository_dispatch`. After a release is published and verified, run
**Actions > Release testing checklist > Run workflow** on the GitHub mirror.
GitHub only runs workflows from the default branch, so
`.github/workflows/release-testing.yml` and `ci/release-testing/` must also be
present on the mirror's `main` (an approved exception to publishing source to
GitHub). Keep both copies identical.

The workflow re-reads the release (it never trusts the payload), skips superseded
pipelines, and opens one issue per pipeline titled
`Release testing: <release title>`. The issue has the APK download link, the release
details and `ci/release-testing/checklist.md`, and is assigned to the user in the
repository variable `RELEASE_TESTER` (currently `paul-weartak`, with Write access so
they can tick boxes). Existing issues, including closed ones, are never recreated.
If the tester has not accepted the repository invitation yet, the issue @mentions
them unassigned; running the workflow again (**Actions > Release testing checklist >
Run workflow**) assigns it.

Edit `ci/release-testing/checklist.md` when features change. Tests:
`python -m unittest discover -s ci/tests` and
`node --test ci/release-testing/create_release_test_issue.test.cjs`.
