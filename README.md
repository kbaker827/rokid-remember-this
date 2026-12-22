# Remember This — Visual Log for Rokid Glasses

[![Buy Me a Coffee](https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png)](https://buymeacoffee.com/goofoo)

A hands-free visual diary app for [Rokid Glasses](https://www.rokid.com/). Arm capture with a
button press on the glasses, say "remember this" (optionally followed by a spoken note), and the
glasses snap a photo and record the audio. A paired Android phone app auto-captions the photo and
transcribes the note via cloud AI services, then stores the result as a searchable timeline entry
— entirely local to the phone.

## Status

The **phone companion app** is implemented and fully tested (22/22 tests passing). The
**glasses-side app** and real Bluetooth transport are not yet started — they're blocked on
obtaining Rokid CXR SDK developer access. See [Open Risks](docs/superpowers/specs/2026-06-16-remember-this-visual-log-design.md#open-risks)
in the design doc.

## Architecture

Two cooperating Android apps, talking over Bluetooth SPP with a chunked, checksummed transfer
protocol:

- **Glasses app** (not yet built): captures a photo + audio clip on a button-press + voice
  trigger, sends them to the phone.
- **Phone companion app** (`phone-app/`, implemented here): receives the capture, auto-captions
  the photo and transcribes the audio via pluggable cloud AI service boundaries, stores entries in
  a local Room database, and exposes a searchable timeline UI built with Jetpack Compose.

Full design rationale, data flow, and error handling are documented in
[docs/superpowers/specs/2026-06-16-remember-this-visual-log-design.md](docs/superpowers/specs/2026-06-16-remember-this-visual-log-design.md).
The implementation plan and task breakdown are in
[docs/superpowers/plans/2026-06-16-remember-this-phone-app.md](docs/superpowers/plans/2026-06-16-remember-this-phone-app.md).

## Phone App Modules

| Package | Responsibility |
|---|---|
| `bluetooth` | Chunked transfer wire protocol (`Chunk`, `ChunkedTransferProtocol`) with SHA-256 checksum verification, behind a `TransferChannel` interface so it's testable without real Bluetooth hardware |
| `transcript` | Parses a raw speech transcript into a user note by stripping the "remember this" trigger phrase |
| `data` | Room-backed entry storage (`EntryEntity`, `EntryDao`, `EntryRepository`) with keyword search and `needsCaption` tracking |
| `ai` | Thin boundaries around cloud vision/speech APIs (`CaptionService`, `TranscriptionService`) — missing client or API failure degrades to `null` rather than crashing |
| `capture` | `CaptureProcessor` orchestrates a single capture: runs captioning + transcription in parallel, always saves an entry even if both AI calls fail |
| `retry` | `CaptionRetryWorker` (WorkManager) retries captioning for entries saved without one |
| `ui` | `TimelineViewModel` + `TimelineScreen` — searchable, reactive timeline UI |

## Building & Testing

Requires JDK 17 and the Android SDK (`compileSdk 34`, `build-tools 34.0.0`). Point
`local.properties` at your SDK install (`sdk.dir=...`, not committed) and run:

```bash
./gradlew :phone-app:testDebugUnitTest
```

All tests run on the JVM via Robolectric/MockK — no emulator or physical device required.

## Follow-up Work

- Real Rokid CXR SDK glasses app: button-arm listener, Camera2 capture, AudioRecord, HUD feedback.
- A `TransferChannel` implementation backed by `android.bluetooth.BluetoothSocket`/
  `BluetoothServerSocket` on both ends (currently only a loopback-testable implementation exists).
- Real `VisionApiClient`/`SpeechApiClient` HTTP implementations once cloud API keys are available.
- On-device manual test pass once hardware/SDK access is available.
