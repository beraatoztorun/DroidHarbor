# Security Policy

## Supported version

Security fixes are applied to the latest source version on the `main` branch.

## Reporting a vulnerability

Do not disclose a suspected vulnerability in a public issue. Use the repository's private **Security > Report a vulnerability** form. Include reproduction steps, affected versions, and the expected impact. Avoid including real notification content, pairing secrets, private files, or other personal data.

## Security notes

- Pairing creates shared key material used to authenticate and encrypt application traffic.
- Application payloads use AES-256-GCM after pairing and request authentication uses HMAC-SHA256.
- Pairing secrets are protected by Android Keystore and macOS Keychain. Bonjour discovery uses a random installation label rather than the user's Mac computer name.
- A remote address is trusted for phone commands only after successful encrypted authentication, and repeated unauthenticated local-network attempts are rate-limited.
- Incoming peers must use loopback, private IPv4, IPv6 link-local, or IPv6 unique-local addresses. Authenticated request IDs are single-use to reject captured packet replays.
- DroidHarbor is intended for trusted local networks and has not undergone an independent security audit.
- Debug Android builds and ad-hoc-signed macOS builds are for development. Public releases should be signed using protected release credentials, and macOS releases should be notarized.
