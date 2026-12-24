# ADB Test Controls

**Work in progress:** point, alert, and server management commands still require
device verification.

ADB Test Controls are included in release and Dev builds and are **off by default**.
Enable them explicitly in WearTAK's Debug Menu. Turn them off when finished.
The receiver checks the broadcast's original UID and rejects callers other than
the ADB shell. Stock `am broadcast` does not share its sender identity, so use
the restricted launcher below instead.

The launcher uses Android's internal broadcast service API because the standard
shell broadcast command does not offer identity sharing. It fails closed if that
API is unavailable. Android 14 or newer is required. Commands require the app's
normal services and configured connections. Only `companion-enable` and
`companion-disable` change the Companion service setting.

These are real messages, alerts, and points, not simulations. Alert creation can
notify TAK users and send SMS if alert SMS is configured. Use an authorized test
network and coordinate with recipients before sending.

## Commands

Replace `SERIAL` with the device shown by `adb devices -l`. The examples use
Dev (`com.weartak.wearos.dev`); for release replace both occurrences of
that package with `com.weartak.wearos`. In PowerShell, paste each line as
shown. Do not include sensitive content in command arguments: host shell history
and process listings may expose them.

```powershell
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev status'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev companion-status'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev companion-policy-status'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev companion-enable'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev companion-disable'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev server-status'
Get-Content -Raw -Encoding UTF8 .\server-ca.pem | adb -s SERIAL shell -T 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev ca-stage'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev ca-stage-clear'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev server-remove name=Ops address=tak.example.invalid port=8089'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev server-edit-stage name=Ops address=old.example.invalid port=8089 new_address=odin-takx-server.local new_port=8089'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev chat destination=RECIPIENT_UID title=CALLSIGN message=TEST route=tak'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev chat destination=All\ Chat\ Rooms title=All\ Chat\ Rooms message=TEST route=multicast'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev chat-received id=CHAT_REQUEST_ID'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev pli-status'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev pli route=multicast'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev alert description=TEST route=multicast'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev cancel-alert uid=ALERT_REQUEST_ID route=multicast'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev point-drop type=friendly title=TEST latitude=41.0 longitude=-87.0 route=multicast'
adb -s SERIAL shell 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev point-remove uid=POINT_REQUEST_ID route=multicast'
adb -s SERIAL logcat -s WearTAK-AdbTest:I '*:S'
```

Group chat requires an existing group with known participants, except for
`All Chat Rooms`.

`status` returning `result=status` confirms that the installed app accepted the
shell request while controls were enabled; a timeout alone does not establish
whether controls are enabled. `companion-status` reports the saved `enabled`
setting, `serviceRunning`, `companionConnected`, and `gatewayReady`.
`companion-enable` and `companion-disable` save only the Companion setting and
report the same fields. Disabling does not remove Bluetooth bonds.
These fields are separate, non-atomic observations; enablement does not guarantee
service startup or a negotiated Gateway connection. License, Bluetooth permission,
network lock, phone management, and managed app restrictions still apply.
`companion-policy-status` reads only the current Android application restriction
`enable_companion_plugin`. Its JSON reports `available`, `present`, `type`, and
`value`; `value` is Boolean only for a Boolean restriction, otherwise null.
Unavailable restrictions produce `available=false` with null remaining fields;
an absent key produces `available=true`, `present=false`, and null type/value.
It does not identify the policy source or change any settings.
The commands reject changes conflicting with the managed Companion setting or
when restrictions cannot be checked. A timeout may occur after the setting was
saved; inspect status before retrying. These commands require a build that includes them; older
installed builds do not gain them when controls are switched on.

For `pli`, `chat`, `alert`, `cancel-alert`, `point-drop`, and `point-remove`,
explicitly select `route=tak`, `route=multicast`, or `route=companion`.
In both Release and Dev, `route=companion` requires a connected, negotiated
Multiwatch Gateway session. It uses the normal Gateway CoT path for PLI, chat,
alert/cancel, and point drop/removal, preserving the watch's negotiated identity.
It never falls back to legacy Companion messages, TAK, multicast, plugins, or SMS.
Use the same commands above with `route=companion`; receiving-watch
`chat-received` checks work unchanged. A disconnected or negotiating Gateway
rejects the request rather than retaining it for reconnect. The normal test
authorization and expiry checks also apply to queued Gateway frames and GATT writes.
TAK/multicast test routes remain blocked during Gateway handoff.
Watch `WearTAK-CompanionAppService` rejection logs distinguish
`phase=gateway_hello_transport` (fixed reasons: `no_peer`, `gatt_unavailable`,
`cccd_disabled`, `app_not_ready`, `peer_not_bonded`, or `transport_not_ready`)
from `phase=gateway_hello_protocol reason=protocol_validation_failed`.
These diagnostics include byte count and exception class, never message content,
session identifiers, parser exception messages, or stack traces.
TAK uses configured server connections, not direct peer unicast. A route
selects the test message's normal dispatch path; it does not suppress
independent background traffic. Existing connection, license, companion handoff,
and location policies still apply. PLI tests respect location permission,
Companion handoff, and the Disabled reporting strategy; they do not enable
other endpoints. Disabled reporting does not suppress alerts or markers, which
may include location information.
Test chat is not queued for retry when its selected route is unavailable.
For an active test alert, use its creation request ID and the same route.
The same command can retry a previously cancelled alert by its exact UID on an
explicitly selected route if a positional cancellation is still stored in the
plugin alert journal, its latest activation matches, and its sender matches this
watch. This journal is not a complete alert history: unknown, superseded,
active ordinary, and queued alerts are rejected. Historical retries rebuild a
fresh cancellation through the alert service; they do not replay stored XML.
Cancellation does not send another emergency SMS. A multicast cancellation gets up to two
additional guarded sends while the service and test authorization remain active.
These are best effort; socket writes do not confirm remote cancellation.
Alert creation requires a valid location;
configured emergency SMS recipients can receive a real SMS. SMS submission
counts do not confirm delivery.
Point drop accepts a paired latitude and longitude, or uses the current fix
when both are omitted. The created point's UID is its request ID. Point removal
accepts only a locally owned point UID. Unsent test point effects are not
replayed after controls are disabled or the app restarts.
`server-status` returns configured, enabled, and connected server counts and
whether server settings are locked or managed. It never outputs server names, addresses,
credentials, or certificates. Connection state reflects current app readiness,
not proof that a remote server received a message.
`ca-stage` reads one public PEM CA from standard input, validates it and stages
it in app-private storage for the existing on-watch review. It does not approve
or activate trust. Confirm the full fingerprint and approve it on the watch.
App-private staging takes precedence over the external `trust/ca.crt` file;
`ca-stage-clear` removes only the private candidate, restoring external-file
review. Neither command changes an approved server CA. Both require enabled
ADB Test Controls and an authenticated shell sender.
`server-remove` requires the existing server's name, host, and port to match.
It respects managed settings and removes that server's associated approved CA.
Its success means the change was saved and any running TAK service refreshed.
If refresh fails after saving, logcat reports `persisted=true`; inspect settings
before retrying. Do not put credentials in these arguments.

`server-edit-stage` requires a unique existing profile matching the supplied name,
host, and port and an unused, different destination. It only prefills the existing
profile editor; it does not save, change identity, or approve a CA. Open that
profile on the watch within five minutes, select **Same server, new endpoint**,
review and approve the destination CA fingerprint, and save. Staging expires
after five minutes, process restart, or disabling ADB Test Controls, and a
matching editor consumes it once. A successful `result=edit_staged` confirms
only that the proposal was staged, not that any server was changed or connected.
Managed or locked server settings reject the command. Use the Release package
`com.weartak.wearos` in both package positions for Release.

### Home grid transfer

`grid-export` and `grid-import` transfer only the home display choice, slot
assignments, and slot layout. Enable ADB Test Controls on both watches. These
commands work with both Release and Dev packages; use the installed package
name in both places on each command.

In PowerShell, export a Release watch to a UTF-8 file. `cmd.exe` preserves the
bytes rather than converting the output to UTF-16:

```powershell
cmd.exe /c 'adb -s SOURCE_SERIAL shell -T "CLASSPATH=$(pm path com.weartak.wearos | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos grid-export" > home-grid.json'
if ($LASTEXITCODE -ne 0) { throw 'Grid export failed; do not import the file' }
```

For Dev, replace both occurrences of `com.weartak.wearos` in the command with
`com.weartak.wearos.dev`. Alternatively, create a UTF-8 `home-grid.json`:

```json
{"version":1,"layout":"quadrants","slot_layout":{"direction":"RIGHT","fraction":0.5,"first":{"slot":0},"second":{"slot":1}},"slots":["map","chat"]}
```

In PowerShell:

```powershell
Get-Content -Raw -Encoding UTF8 .\home-grid.json | adb -s TARGET_SERIAL shell -T 'CLASSPATH=$(pm path com.weartak.wearos | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos grid-import'
```

Export uses a read-only, fixed-path provider protected by a shell-held permission
and an actual shell UID check. The provider remains registered, but every read
requires a short-lived, single-use grant from the shell-authenticated receiver.
Disabling ADB Test Controls revokes pending grants and stops further writes;
bytes already delivered or buffered cannot be recalled. Grid data and grants
are not logged. An incomplete or timed-out export is rejected before output.
ADB shell sessions share an Android UID; do not use this on a device with
untrusted shell access.
An already admitted grid import may finish before the toggle completes. If an
import times out, inspect the grid before retrying.

The JSON contains shortcut names and plugin package names, not profile, server,
or credential settings. Keep the file private.
`layout` is `classic` or `quadrants`; `slots` lists assignments by index.
Built-in keys are `map`, `chat`, `alerts`, `plugins`, `settings`, `marker`,
`bloodhound`, `status`, `indicators`, `callsign`, `time-local`, and `time-utc`;
use `null` for an empty slot or `installed-plugin:<package>` for a plugin.
Every slot index must occur exactly once in `slot_layout`. A split has direction
`RIGHT` or `BELOW`, a fraction strictly between 0 and 1, and `first`/`second`
child layouts, each either a split or `{"slot": index}`. Assignments may not
repeat.
The versioned JSON is limited to 16 KiB and 64 slots; invalid or unsupported
grids are rejected without changing the existing grid. Import rejects the entire
grid when any plugin package is not discovered on the destination. Release and
Dev plugin package names may differ: no suffix-based mapping is assumed. Inspect
and edit the JSON to use the exact installed destination package names, then
retry. Other grid settings are not applied on rejection. Cross-channel grids
with plugins are not transferable without mapping package names. Turn ADB Test
Controls off when finished.

### Profile comparison and updates

`profile-check` compares one or more requested fields and returns only a
per-field Boolean, never the stored or requested values. `profile-set` validates
all fields before writing them together. Identity changes respect active
phone-managed settings; an active session or pending managed snapshot rejects
the entire identity update. This conservative guard also covers session
transitions. Existing watch-owned snapshots and identity-triggered PLI refreshes
are preserved.

Both commands take UTF-8 `key=value` lines from standard input, not command
arguments. Allowed keys are `callsign`, `team`, `role`, `height`, `weight`,
`birthyear`, `sex`, `usertype`, `pants`, and `waist`. Use the same values offered
in the app's settings. Height uses feet-inches, for example `6-1`. Input is
limited to 2,048 bytes, with at most one line per key and 128 bytes per value.
Do not put personal profile values into shell history or shared files.

For example, enter non-sensitive test values in a local prompt:

```powershell
$profile = Read-Host 'Enter one field as key=value'
$profile | adb -s SERIAL shell -T 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev profile-check'
$profile | adb -s SERIAL shell -T 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev profile-set'
Remove-Variable profile
```

Pipe multiple lines for a single atomic update. For release replace both Dev
package names with `com.weartak.wearos`. Disabling controls immediately rejects
new requests and disables the receiver; the toggle finishes disabling after an
already admitted profile write finishes. A timed-out request may have committed:
compare the profile before retrying.

For server enrollment, enter credentials in the secure prompt and send them over
standard input, not command arguments. This creates or updates an exact matching
server and requests normal registration. Saved server settings and connection
retries remain after ADB Test Controls are disabled.

```powershell
$credential = Get-Credential
@{ username = $credential.UserName; password = $credential.GetNetworkCredential().Password } | ConvertTo-Json -Compress | adb -s SERIAL shell -T 'CLASSPATH=$(pm path com.weartak.wearos.dev | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos.dev server-enroll name=Ops address=tak.example.invalid port=8089'
```

`result=saved registration=requested` confirms persistence and registration
request, not successful enrollment or connection. If registration fails after
saving, logcat reports `persisted=true`. Existing connection logs may expose
server addresses and certificate details.

Requests are limited to 10 per minute. Chat text is limited to 512 UTF-8 bytes,
alert descriptions to 256, and other values to 128. Unknown commands, extra
arguments, and unavailable services are rejected.

Logcat reports a generated request ID, acceptance or rejection, and the result.
Chat inbox diagnostics report aggregate counts without room or message details.
`submitted` means the service request was handed off; `queued` means it is
waiting. `route_offered` means the normal dispatcher invoked a route, **not**
that a remote peer received it. Confirm end-to-end delivery on the recipient.
For ADB test chat, the sender's request ID is also the wire message ID. With
ADB Test Controls enabled on the receiving watch, `chat-received id=CHAT_REQUEST_ID`
returns JSON `received=true` only when a non-self message with that ID is in its
current inbox. `false` does not prove delivery failed: the message may be delayed,
removed, or not yet restored. It does not report message content or prove the user
read it. This lookup uses the same ADB toggle and caller checks as other commands.
`route=... write=succeeded` reports a local socket write, not receipt; a TAK
request can report multiple writes, one per eligible server. No write result is
guaranteed when no server reaches the write stage.
The launcher waits for the matching result; an enqueue alone is not success.

## Read TAK endpoint setting

With ADB Test Controls enabled, this release command returns one JSON object
on standard output. Replace `<SERIAL>` with the device serial:

```powershell
adb -s <SERIAL> shell 'CLASSPATH=$(pm path com.weartak.wearos | cut -d: -f2) app_process /system/bin com.aitech.weartak_civ.service.AdbTestControlLauncher com.weartak.wearos tak-endpoint-status'
```

For Dev, replace both `com.weartak.wearos` package references (in `pm path`
and after the launcher class) with `com.weartak.wearos.dev`; do not change
the launcher class name. Example output:

```json
{"requestId":"c79325e4-bbc5-49c7-af4a-22d1e8999d51","command":"tak-endpoint-status","storedValue":false,"effectiveValue":false,"source":"stored"}
```

When the key is absent, `storedValue` is `null`, `source` is `default`, and
`effectiveValue` is the app's default (currently `true`). The launcher waits
up to 10 seconds for the request-specific logcat result. `stored` indicates
the key exists, not who set it: managed configuration or an existing app
migration can also write it. The diagnostic reads the same DataStore snapshot
as the endpoint service and does not change settings. Normal DataStore
migrations may run on first access. It does not report server connectivity or
license state. When controls are disabled or the request fails, no JSON result
is emitted and the command exits nonzero.
