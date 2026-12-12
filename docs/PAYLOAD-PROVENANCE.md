# Payload provenance and redistribution status

## File

- Path: `app/src/main/assets/rpi_payload.bin`
- Size: 23,456 bytes
- Used by: `Console.loadPayload()` (sends it to the PS4 PayLoader port 9090 when port 12800 is not
  listening).

## Current status

- **Origin:** not confirmed. The file name suggests an RPI payload loader, but the repository does
  not contain a source URL, commit, author or license notice.
- **License:** not confirmed.
- **Redistribution authorization:** not confirmed.
- **Modifications:** unknown; there is no baseline to compare against.

## Plan requirement (PKG_BRIDGE_V1.1 section 10.4)

Do not redistribute the payload until its origin, license and copyright notices are verified.
If redistribution is not authorized, remove it from the APK and provide it through an authorized
download or a user-supplied payload mechanism instead.

## Decision for V1.0.1

The file stays in the APK because removing it breaks the current "Conectar" flow (the app loads the
payload when the PS4 is not already listening on port 12800). This is a deliberate, documented
risk, not a license verification.

## Required follow-up before a public store distribution

1. Identify the exact upstream repository, release and commit of `rpi_payload.bin`.
2. Record its license and copyright notice.
3. Compare the bundled bytes with the upstream artifact and document any modification.
4. If redistribution is not allowed, replace the bundled asset with a user-provided or
   separately-downloaded payload.
5. Add the attribution to `docs/THIRD-PARTY-NOTICES.md` and the release notes.
