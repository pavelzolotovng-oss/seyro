# SEYRO VPN 2.0

Status: design, not implemented.

## Sources of truth
GitHub stores source, build workflows and signed APK releases. CORE (existing FastAPI website and MariaDB) is the sole authority for accounts, subscriptions, VPN endpoints and configurations. No hardcoded VPN endpoints. Never commit credentials or signing keys. CORE API contract must be verified before integration.

## Android
Kotlin, Jetpack Compose, Android VpnService, Xray-core with VLESS Reality TCP and XHTTP. Verify native integration and ABI compatibility before release. Independent modules for VPN engine, CORE API, routing, connection management, subscription refresh, secure storage and APK updates.

## Routing
Default smart mode: Russian domains (.ru, .su, .xn--p1ai) and verified Russian IPv4/IPv6 ranges direct; other traffic through VPN. Explicit proxy exceptions precede direct country rules. Support full tunnel, custom rules and optional LAN bypass. Bundle licensed geo databases, validate updates and retain last known good version. Route DNS consistently, prevent unintended IPv6/DNS bypass. Test domain/IP conflicts and failure modes. GitHub may distribute routing assets; CORE remains authority for VPN server data.

## Connection
Refresh configurations from CORE; retain last valid configuration subject to subscription policy. Reconnect with bounded backoff, select healthy IN, never silently bypass VPN for proxy-classified traffic. CORE is not in the VPN data path.

## Updates
GitHub Actions builds and tests APK, publishes signed releases and version metadata. Client checks on startup and periodically (proposed six hours), verifies version, SHA-256 and expected signing certificate, requests Android installation confirmation. Keep signing key outside source tree. No silent installation assumption.

## Acceptance
Test real Android devices, TCP/XHTTP, IPv4/IPv6, Russian routing, DNS, network changes, CORE outage, subscription expiry and signed upgrade preserving app data. Do not copy proprietary APK code or assets without permission.
