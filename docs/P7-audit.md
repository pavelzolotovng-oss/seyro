# P7 audit and release gates

## Verified baseline
At 14984ba, ci/build-native.sh pins libXray v26.11.9, resolves its Xray dependency via Go modules, patches Android TUN, and builds for Android API 26. The exact Xray dependency revision still needs verification. No new native engine is enabled.

## Open audit items
- Verify upstream versions, licenses, Android ABI support and lifecycle ownership.
- Verify compatibility with the existing single VpnService and P6 process boundary.
- ByeDPI upstream README describes a local SOCKS proxy; this is not evidence of compatibility with SEYRO or Reality.
- Zapret2 source retrieval returned 404 during the initial audit. Happ capabilities remain unverified.
- Do not infer functional compatibility from a configuration field or successful compilation.

## Release gates
Standard mode remains independent. No experimental engine is enabled by default.
Remote configuration must be data only, bounded, authenticated, versioned and atomically stored. Reject executable content, arbitrary scripts and unknown schema versions. A failed update must preserve the last valid configuration or Standard.
Require lifecycle, cancellation, rollback, resource and physical-device compatibility evidence before enabling a new engine.
Preserve all P0–P6 tests and the existing APK signing and update flow.
CORE and IN/OUT remain unchanged pending separate approval.

## Current limitations
P6 IPC client exists but is not yet wired to UI or isolated into a separate process.
CI 431 passed build, development and UI; resource test parallelDns failed with a socket timeout. Stable publication was skipped.
