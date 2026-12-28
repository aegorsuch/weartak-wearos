# Companion map synchronization

## Phone route catalog

The watch advertises `phoneRouteVersion: 1` in `watch_info.payload` and supplies
a fresh `phoneRouteSession` UUID for each single-bond connection. In Gateway
mode, `gateway_ready` advertises `phoneRouteVersion: 1`; the Gateway session
token fences catalog snapshots.

The phone sends `phone_routes_snapshot` with the session at the top level and
`payload: { routeVersion: 1, sequence, routes }`. Each snapshot is complete:
an empty `routes` array removes all phone-owned mirrors. The watch validates
the entire snapshot before replacing its mirror catalog, ignores stale
sequences and sessions, and never replaces or removes standalone or TAK-network
routes. A source/UID collision with a non-phone route rejects the entire snapshot.
Mirrors without a stale time are kept in memory, not restored after process restart;
the phone must resend a snapshot after reconnection.

Limits: 8 routes, 64 points per route, 128 points total, 6,000 UTF-8 bytes per
route record, and 65,536 bytes per snapshot. Routes require at least two valid
latitude/longitude points. Oversized, malformed, duplicate, or out-of-range
records reject the whole snapshot; the previous catalog remains intact.

Watches also advertise `phoneRoutePartialVersion: 1` in `watch_info.payload`.
Gateway mode enables it only when the phone offers that version in
`gateway_hello` and the watch echoes it in `gateway_ready`. A capable phone may
send `phone_routes_partial` with the same session and payload format as a
snapshot. It atomically adds or updates the listed mirrors without removing
omitted routes. Partial messages and full snapshots share a session sequence.
The retained mirror catalog remains limited to eight routes and 128 points;
an update exceeding either limit is rejected without advancing the sequence.
The phone must prove its catalog is complete and restored before sending an
authoritative snapshot that removes absent mirrors; its restore-finished flag
alone does not establish that proof.

The watch also advertises `phoneRouteDeleteVersion: 1` in `watch_info.payload`.
Gateway mode enables it only when the phone offers version 1 in
`gateway_hello` and the watch echoes it in `gateway_ready`. Route upserts may
include a `revision`, exactly 64 lowercase hexadecimal characters containing
the sender's SHA-256 revision. Its bytes do not count toward the legacy
6,000-byte route-record limit; the complete message remains limited to 65,536
bytes.

A capable phone may send `phone_route_delete` with the same top-level session
and a payload containing `routeVersion: 1`, the shared `sequence`, original
`serverId`, `uid`, and the route's last-sent `revision`. The watch removes only
an unchanged phone mirror imported with that exact revision in the current
connection session. Malformed, stale, unowned, edited, or mismatched routes
remain intact; deletion never removes a TAK/network route. The watch-local
**Remove from watch** action remains local and does not request deletion on the
phone. Partial updates never imply deletion by omission.

Route display is separate from route-follow navigation. Catalog sync does not
start, stop, or alter navigation.

## Phone Red X

For single-bond connections, the watch advertises `phoneRedXVersion: 1` and a
fresh `phoneRedXSession` in `watch_info.payload`. Gateway peers negotiate
`phoneRedXVersion: 1` in `gateway_hello` and `gateway_ready` and use the Gateway
session token. Older peers continue without this feature.

The phone sends `phone_red_x_state` with the session at the top level and
`payload: { version: 1, sequence, visible, lat, lon }`. Coordinates are
required and must be valid when visible; both must be omitted when hidden.
Each snapshot replaces the prior state. The watch rejects stale sequences and
sessions, clears the display on disconnect, and keeps no persistent copy.
Periodic full snapshots with increasing sequence numbers can recover a dropped
message; enqueueing a BLE message is not a delivery acknowledgment.

## Gateway Bloodhound

Gateway Bloodhound is enabled only when the phone advertises
`gatewayBloodhoundVersion: 1` in `gateway_hello` and the negotiated Gateway
session is ready. The watch acknowledges version 1 in `gateway_ready`.
Older peers continue without this feature.

The watch sends `gateway_bloodhound_command` (`msgType`) with version, session,
command UUID, and a payload containing action, expected revision, track ID, and
target. Start uses a null track ID; stop uses the active track ID and a null
target. Phone state and results use `msg_type`. Phone state is authoritative
and includes a monotonic revision, active flag, track ID, and optional target.
Results are sent only to the requesting watch; state changes are shared with
all Gateway peers, including late joiners.

ATAK owns target coordinates. The phone validates commands against native
state and reports success only after observing the requested transition. A
timeout is a failure result; any later native change is delivered separately
as authoritative state. Session/revision checks reject stale commands and
updates. Bloodhound sharing does not change route navigation behavior.
