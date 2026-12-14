# WEARTAK-SIM-DEV

Run WearTAK Dev in a dedicated Wear OS emulator without a watch or ATAK.

## Requirements

- 64-bit Windows on Intel or AMD, with virtualization enabled and a supported
  [Android emulator hypervisor](https://developer.android.com/studio/run/emulator-acceleration).
- .NET Framework 4.5 or newer, internet access and several GB of free disk space.
- No separate Java installation or adjacent launcher scripts.

## Start

1. Download the standalone EXE from the
   [WearTAK-Dev release](https://github.com/aegorsuch/weartak-wearos/releases/tag/WearTAK-Dev).
2. Double-click the EXE and keep its console open.
3. On first run, read the [Android SDK terms](https://developer.android.com/studio/terms).
   Answer `y` only if you accept all Android SDK tool and package licenses.
   The launcher then accepts individual SDK license prompts automatically.
4. If Windows has no ADB key, approve creation of a new key under
   `%USERPROFILE%\.android` when prompted. Existing keys are never replaced.
5. The launcher checks actual CPU acceleration before downloading the APK or
   starting the emulator. If needed, approve enabling **Windows Hypervisor
   Platform** in the console, then approve Windows' administrator prompt.
   Setup uses `/NoRestart`; the launcher never requests or forces a restart.
6. Wait for the emulator and WearTAK Dev to launch. Close the emulator when
   finished. Launch the same EXE again to check for the latest Dev APK.

Yes/no prompts accept `y` or `n` in either case.

### CPU acceleration setup

When acceleration already works, no administrator approval or Windows change
is needed. Otherwise the launcher offers Microsoft's Windows Hypervisor
Platform, enables only that feature and its required dependencies with DISM,
and rechecks actual emulator acceleration. Declining setup or cancelling UAC
stops startup without attempting the feature change. Existing working
hypervisors remain usable.

**Enabling the platform does not guarantee immediate use.** Windows may require
a restart to activate its hypervisor. If acceleration works after setup, the
launcher continues immediately; otherwise it stops with copyable diagnostics
instead of repeatedly launching a failing emulator. If Windows reports a
restart is required, setup remains saved until a normal, user-scheduled
restart. There is no supported restart-free workaround on a PC whose
hypervisor is not yet active. If restarts are prohibited, use an already
configured PC or ask the administrator to arrange setup.

If firmware virtualization is disabled, enable Intel VT-x or AMD SVM using
the PC manufacturer's BIOS/UEFI instructions. The launcher does not change
firmware, boot configuration or security settings, install the retiring
Android Emulator Hypervisor Driver, or restart Windows. If the Windows
feature is already enabled but acceleration is unavailable, the launcher
reports that condition instead of reinstalling it.
See [Google's Windows Hypervisor Platform setup instructions](https://developer.android.com/studio/run/emulator-acceleration#vm-windows-whpx).

If startup fails, copy the console text before pressing Enter to close it.
The console includes the simulator build, Windows/CPU details, emulator arguments,
and live `[emulator stdout]` / `[emulator stderr]` messages, including the actual
emulator error before an exit-code summary. Windows profile paths in emulator
output are replaced with `%USERPROFILE%`. Review the text before sharing: other
local paths and emulator system details may remain. No app logcat, credentials,
or certificate contents are collected, and no diagnostic file is created.

For automated or background runs, set `WEARTAK_SIM_HEADLESS=1` before launching
to suppress the emulator window while keeping its isolated emulator and app
running.

The EXE is not Authenticode-signed; Windows SmartScreen may warn about it.
The [signed update manifest](https://raw.githubusercontent.com/aegorsuch/weartak-wearos/weartak-sim-dev-update/wearos-demo/update-manifest.json)
authenticates future launcher downloads but does not remove that Windows warning.
Older launchers that used release-sidecar manifests must be updated manually
once after those sidecars are removed. The launcher checks for a newer verified launcher
before checking the Dev APK. It falls back to the last verified APK only for
transient network failures; invalid metadata, hashes, signatures or APKs stop
with an error instead. Cached APK is rechecked for package, ABI and pinned
signer on every run.

The launcher downloads Eclipse Temurin Java, official Google Android
command-line tools, platform tools, emulator, build tools and the Wear OS 5.1
x86_64 image. Downloads and first boot may take several minutes.

Each run selects the x86_64 emulator APK from the public Dev release, checks
its release SHA-256, package, native ABI and pinned Dev signing certificate,
then installs it on the dedicated emulator. It refuses ambiguous or unsupported
release metadata. In-app catalog updates remain subject to Android installer
confirmation.

SDK, Java, emulator data and settings live under `%LOCALAPPDATA%\WEARTAK-SIM-DEV`.
Windows ADB also reads its standard profile key at `%USERPROFILE%\.android\adbkey`.
The launcher uses a separate ADB server with USB and network discovery disabled
and targets its dedicated emulator explicitly. It does not wipe the demo
emulator on reruns or modify other SDKs, AVDs or devices. The dedicated AVD's
hardware keyboard is enabled so the computer keyboard can be used.

New demo AVDs use Google's Wear OS Large Round profile: 454x454 pixels at
320 dpi (227 dp across), instead of the 192 dp Small Round viewport. Normal
Android font scaling applies; WearTAK typography is unchanged. Existing AVDs
keep their display configuration, accessibility choices and app data. The
launcher never forces a font-size reset on restart or APK update.

When explicitly configured for a local Windows user, the launcher binds a DNS
resolver to an available loopback address on port 53 and maps one `.local` hostname to the emulator's
host gateway `10.0.2.2`. The hostname is stored in user- and machine-bound encrypted Windows
configuration, not in the distributed EXE. Other queries go to the host's currently configured DNS
servers, including after network changes. Other local processes can query this loopback address, but the
launcher does not change host DNS settings. If the resolver cannot start, the
launcher reports the problem and uses the emulator's normal DNS. The resolver
is off by default. Server
certificate and hostname verification remain required.

## Build and publish

Run `.\Build-WEARTAK-SIM-DEV.ps1 -OutputDirectory <absolute-existing-directory>`
from the `wearos-demo` folder on Windows with the .NET Framework C# compiler
installed. This produces a
uniquely named single EXE and prints its SHA-256; it does not build the APK or
publish anything. The EXE embeds `WearTAK-Dev.ico`, converted from the published
WearTAK Dev app icon at its original resolution and smaller Windows icon sizes.

Run `python -m unittest discover -s tests -v` from that folder for focused
offline checks. To test the published EXE instead of a rebuilt binary, set
`WEARTAK_SIM_EXE_UNDER_TEST` to its absolute path and
`WEARTAK_SIM_EXE_SHA256` to its expected SHA-256 before running the tests.
The repository includes the GPL-3.0 license in `LICENSE`.

To sign a launcher-update manifest, run
`.\Sign-WEARTAK-SIM-DEV-Update.ps1 -ExePath <absolute-exe-path> -ManifestPath <new-absolute-json-path>`.
The first run creates a per-user DPAPI-protected RSA signing key under
`%LOCALAPPDATA%\WearTAK\WEARTAK-SIM-DEV-UpdateSigning`; keep its private key
out of source archives and release assets. The matching public trust key is
embedded in the EXE. This manifest signature is separate from Windows
Authenticode signing.

Only publish after testing the standalone first-run, rerun and update flow.
Sign the new EXE's update manifest as `update-manifest.json` and commit it with
the corresponding launcher source on the `weartak-sim-dev-update`
branch. Upload the uniquely named EXE to the WearTAK-Dev prerelease, then
independently download it and compare its SHA-256 and signature. Verify the raw
manifest and corresponding source are public before removing superseded
simulator assets. If upload status is uncertain, inspect the release before
retrying. Preserve APKs and Stable assets.
