# Security Policy

## Supported versions

AgyPocket is in early development. Only the latest public release is supported with security fixes.

| Version | Supported |
| --- | --- |
| latest | Yes |
| older releases | No |

## Reporting a vulnerability

Please do not open a public GitHub issue for security reports.

Send a private report by using GitHub Security Advisories if available, or contact the maintainer directly.

Include:

1. Affected version or commit.
2. Android version and device model.
3. Whether the issue affects Internal Engine, External Bridge, Termux, AVF Linux Terminal, or remote bridge mode.
4. Reproduction steps.
5. Impact assessment.
6. Logs, screenshots, or proof-of-concept code if safe to share.

## Expected response

The maintainer aims to:

1. Acknowledge valid reports within 7 days.
2. Confirm impact and affected versions.
3. Prepare a fix or mitigation.
4. Publish a patched release.
5. Credit the reporter unless anonymity is requested.

## Security boundaries

AgyPocket can control local development tools, files, Android build tooling, APK installation flows, Self-ADB flows, and Antigravity ACP sessions.

High-risk areas:

1. Pairing links and QR codes.
2. Bearer token storage and transport.
3. Remote bridge mode.
4. Full storage access.
5. Turbo mode and autonomous agent permissions.
6. APK installation.
7. Self-ADB pairing and screenshots.
8. Embedded native binaries.

## Current limitations

Remote bridge connections should only be used on trusted networks until TLS certificate pinning is implemented.

Turbo mode grants broad local authority. Use it only with trusted workspaces and review generated diffs before installing or running generated APKs.

## Secrets

Never commit:

1. Android signing keystores.
2. Gemini API keys.
3. OAuth tokens.
4. Bearer tokens.
5. Pairing PIN files.
6. `libagy.so` binaries without a documented source and checksum.
