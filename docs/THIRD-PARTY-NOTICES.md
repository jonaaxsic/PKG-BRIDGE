# Third-party notices

PKG BRIDGE includes the following third-party component:

## rpi_payload.bin

- Location: `app/src/main/assets/rpi_payload.bin`
- Purpose: bootstraps the PS4 PayLoader server when the console is not already listening on port
  12800.
- Origin and license: **unverified**. See `docs/PAYLOAD-PROVENANCE.md`.

The application code uses the Android framework and the Kotlin standard library. The JVM test
suite uses JUnit 4 (`junit:junit:4.13.2`, Eclipse Public License 1.0) only at test time; it is not
packaged in the APK.

No other third-party source code or assets are bundled at this time.
