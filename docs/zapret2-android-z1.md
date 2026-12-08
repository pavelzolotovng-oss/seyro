# Z1 — zapret2 Android

Status: feasibility audit; runtime integration not implemented.

Upstream: https://github.com/bol-van/zapret2 (nfqws2 C engine and Lua strategies). Pin an audited revision and verify redistribution terms before importing source or binaries.

## Existing SEYRO integration points

- AndroidManifest.xml: SeyroVpnService and VpnSnapshotBridge run in :vpn.
- SeyroVpnService.kt: CoreLifecycle currently delegates to XrayEngine and owns the TUN lifecycle.
- app/build.gradle.kts: existing native dependency libs/libxray.aar.

## Rootless constraints

Android VpnService provides IP packets through a TUN descriptor, not NFQUEUE. Ordinary protected TCP/UDP sockets do not provide arbitrary raw packet injection or TCP header control. A userspace forwarding adapter is required; upstream strategy compatibility must be established individually, not assumed. No root, shell firewall rules, or second simultaneous VPN service.

## Implementation gates

1. Verify upstream licensing, revision, dependencies and Android NDK ABI support.
2. Build an isolated offline native proof of concept with deterministic packet fixtures; no network interception enabled by default.
3. Define explicit TUN ownership, protected socket ownership, cancellation and bounded shutdown before connecting to the service.
4. Verify IPv4/IPv6, TCP/UDP, DNS, MTU, network transitions and unsupported strategy handling. Never silently route traffic outside the selected mode.
5. Preserve existing Xray behavior, CORE and all resource/update tests. Require existing CI plus new lifecycle tests before enabling an experimental mode.

Z1 does not advertise a working zapret2 engine. CI 579 failures remain separate release blockers.
