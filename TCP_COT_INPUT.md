# Local TCP CoT input (WEARTAK-405)

WearTAK receives TAK Protocol v0 CoT XML on TCP port `4242`, matching
ATAK's default TCP input port. Connect to the watch's selected Wi-Fi IPv4
address and send UTF-8 XML events terminated by `</event>`. Events may span
socket reads or arrive consecutively without newlines.

The listener runs when local Wi-Fi is available and direct watch transports
are not suppressed by Companion handoff, even if TAK Servers is disabled.
It binds the selected Wi-Fi IPv4 address, not a wildcard address, and accepts
only remote IPv4 peers on that Wi-Fi link. It does not listen on cellular,
VPN, or other local addresses. Wi-Fi network/link changes, Companion handoff,
and service shutdown close the existing listener and connections.

## Trust and command replies

**TCP input is unauthenticated, including when TAK Servers is disabled.
When Commands is enabled, reachable peers can change watch settings using
supported commands under the existing Commands policy. Use only trusted
local networks.**

Existing command enablement, managed-setting locks, message freshness, and
replay protections remain in effect. Command replies are written only to
the originating live TCP connection, identified internally by an opaque
connection ID, separate from the stable `tcp:<peer IPv4>:4242` ingestion
source. Successive connections from the same peer update and delete the
same source-owned CoT copies without reusing their reply connection IDs.
No CoT-provided address authorizes a reply destination.
Keep the connection open to receive replies. Disconnection, oversized
replies, write errors, and timeouts fail explicitly; no automatic reconnect
or fallback to another peer is attempted. Commands requiring a confirmed
warning write cannot apply when that write fails.

Peer route-package requests retain the actual sender address and active
Wi-Fi session and use the existing source-bound peer HTTPS downloader and
validation. Package acknowledgements remain unsupported for local peers.

## Resource limits

| Resource | Limit |
| --- | --- |
| Concurrent peers | 2 |
| CoT event or reply | 256 KiB UTF-8 |
| Received bytes per connection | 1 MiB |
| Connection lifetime | 60 seconds |
| Idle or incomplete-event timeout | 30 seconds |
| Reply write deadline | 5 seconds |

Malformed UTF-8 and oversized events are rejected. Input buffering is
bounded independently of the existing character-based CoT stream framer.
Listener failures are logged and retried after five seconds; permission
denials stop retries until configuration changes.

This adds TCP input, not automatic peer discovery or location acquisition.
It does not request GPS fixes or fix missing PLI when no location is
available. Physical-watch and live-network interoperability testing
requires separate authorization and coordination.
