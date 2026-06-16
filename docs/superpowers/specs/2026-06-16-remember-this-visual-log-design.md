# Remember This — Visual Log for Rokid Glasses — Design

## Summary

A hands-free visual diary app for Rokid Glasses. The user arms capture with a
button press on the glasses, says "remember this" (optionally followed by a
spoken note), and the glasses snap a photo and record the audio. A paired
Android phone app receives the capture, auto-captions the photo and
transcribes the note via cloud AI services, and stores the result as a
searchable timeline entry — entirely local to the phone for v1.

This is a two-app system: a glasses-side Android app (Rokid CXR SDK) and a
phone-side Android companion app, talking over Bluetooth SPP. Android first;
iOS companion app is an explicit future phase, not part of this spec.

## Background / Context

- Rokid Glasses are a full Android device (camera, mic, AR HUD), not a dumb
  Bluetooth peripheral. Apps run natively on the glasses using Rokid's CXR
  SDK (Camera2 API, AudioRecord, Jetpack Compose for the HUD).
- The established pattern in the Rokid developer community is: glasses
  capture raw media, a paired phone app does the heavy AI processing (cloud
  vision/STT/TTS) over a Bluetooth SPP link with chunked transfer + ACK
  handshaking. This spec follows that pattern rather than inventing a new
  one.
- Sources consulted: https://github.com/buildwithfenna/rokid-docs,
  https://github.com/RokidGlass/,
  https://medium.com/@20x05zero/building-an-ai-powered-ar-assistant-for-rokid-glasses-camera-photo-analysis-and-voice-commands-b5788c79d51a
- User has the physical glasses but not yet Rokid SDK/developer access at
  time of writing. This spec is written ahead of that access being granted;
  implementation is blocked on receiving SDK credentials.

## Goals

- Capture a "moment" (photo + optional spoken note) hands-free via a button
  press + voice phrase, with minimal friction.
- Automatically caption/tag captured photos via AI so entries are useful
  without requiring the user to write descriptions manually.
- Store entries locally on the phone, browsable as a timeline and searchable
  by keyword.
- Degrade gracefully: never lose a capture due to network/API failure, even
  if it temporarily lacks an AI caption.

## Non-Goals (v1)

- iOS companion app (future phase, after Android version is validated).
- Cloud sync / multi-device access (local-first only for v1).
- Publishing entries to a public web blog.
- Semantic/visual similarity search (v1 search is keyword-based over
  caption/tags/transcript text).
- Always-on wake-word listening (v1 requires a button press to arm
  listening, for battery and privacy reasons).

## Architecture

Two cooperating Android apps:

- **Glasses app** (Rokid CXR SDK, Kotlin): runs on the glasses. Listens for a
  button-arm event, opens a short listening window for the "remember this"
  phrase + optional note, captures one photo via Camera2 on trigger, records
  the audio clip, and transmits both to the phone.
- **Phone companion app** (Kotlin): Bluetooth SPP server. Receives the
  photo+audio package, runs AI captioning and transcription, writes a
  complete entry to a local Room database, and provides the timeline/search
  UI.

Transport: Bluetooth SPP, chunked binary transfer (4KB chunks) with
per-chunk checksums and ACK/retry, plus JSON metadata over the same stream —
matching the pattern used in existing Rokid community reference apps.

## Components

### Glasses app

- `CaptureTrigger` — handles the button-arm event, opens a ~5s mic-listening
  window for the "remember this" phrase + optional trailing note.
- `MomentCapturer` — takes one photo (Camera2) and records the audio clip on
  trigger.
- `Transport` — chunks photo + audio, sends over Bluetooth SPP, handles
  ACKs/retries/checksums; buffers locally (cap: last 20 pending captures,
  drop-oldest with HUD warning beyond that) when disconnected from the phone.
- `HudFeedback` — shows brief on-display state via Jetpack Compose:
  "Listening...", "Saved", or "Saved (syncing)" when buffered for later
  transport.

### Phone app

- `BluetoothServer` — receives chunked transfers, verifies checksums,
  requests re-send of corrupt chunks, reassembles photo + audio file.
- `CaptionService` — sends the photo to a cloud vision API, returns a
  caption + tags. Optional dependency: missing/failed API key means
  captioning is skipped, not a hard failure.
- `TranscriptionService` — sends the audio clip to a cloud STT API, returns
  the transcript. The literal "remember this" trigger phrase is stripped
  from the transcript; anything remaining becomes the user's note (empty is
  valid — auto-caption stands alone).
- `EntryRepository` — single interface for writing/reading entries
  (`{id, timestamp, photo_path, ai_caption, tags[], user_note,
  raw_transcript, needs_caption}`) against Room (SQLite). Storage backend
  is hidden behind this interface so it can be swapped for a cloud-synced
  implementation later without touching other layers.
- `RetryWorker` (WorkManager) — periodically retries captioning/
  transcription for entries saved with `needs_caption = true`, capped at a
  few attempts before leaving the entry permanently marked
  "needs manual caption."
- `TimelineUI` — scrollable list/grid of entries by date; tap to view full
  photo, caption, and note.
- `SearchUI` — keyword search across caption/tags/transcript text (SQLite
  `LIKE` or FTS, not semantic search, per Non-Goals).

## Data Flow

1. User taps the glasses button → glasses arms a ~5s listening window, HUD
   shows "Listening...".
2. User says "remember this" (+ optional note).
3. Glasses capture one photo immediately on trigger detection, plus the
   audio clip covering the spoken phrase/note.
4. `Transport` sends photo + audio to the phone over Bluetooth SPP (chunked,
   checksummed, ACK'd).
5. Phone reassembles the package; `CaptionService` and `TranscriptionService`
   run in parallel.
6. Phone strips the "remember this" trigger phrase from the transcript;
   remaining text becomes `user_note`.
7. `EntryRepository` writes one entry row with timestamp, photo path,
   caption, tags, note, and raw transcript.
8. Phone ACKs success back to the glasses → HUD shows "Saved". On
   processing failure, the raw photo+audio is still saved
   (`needs_caption = true`), and `RetryWorker` retries later — no capture is
   ever lost due to a captioning failure.
9. `TimelineUI` updates automatically via Room + Flow/LiveData observer.

## Error Handling

- **Bluetooth disconnected at capture time:** glasses buffer locally (cap 20
  pending, drop-oldest beyond that with a HUD warning) and retry transport
  on reconnect; HUD shows "Saved (syncing)".
- **Phone app not running:** same buffering behavior as above.
- **Cloud vision/STT failure or timeout:** entry saves with
  `ai_caption = null` / `raw_transcript = null` and `needs_caption = true`;
  `RetryWorker` retries on a backoff schedule, capped at a few attempts, then
  marks the entry as needing manual caption.
- **No API keys configured:** captioning/transcription is skipped entirely;
  app still functions as a plain photo+audio log. Captioning is an
  enhancement layer, not a hard dependency.
- **Corrupt/partial chunk transfer:** per-chunk checksum; mismatch triggers
  re-send of that chunk only, not the full transfer.

## Testing

- **Unit (glasses app):** `CaptureTrigger` phrase-detection logic,
  `Transport` chunking/ACK/retry/checksum logic — using mocked
  Bluetooth socket, Camera2, and AudioRecord interfaces.
- **Unit (phone app):** `CaptionService`/`TranscriptionService` against
  mocked API responses (success, timeout, error); `EntryRepository` against
  an in-memory Room DB; transcript-stripping logic (e.g.
  "remember this, great sunset" → note = "great sunset").
- **Integration:** simulate the full pipeline with a fake loopback
  Bluetooth transport feeding real `EntryRepository` and `CaptionService`
  (API mocked), verifying correct DB rows for both the happy path and the
  degraded-save/retry path.
- **Manual/on-device:** validate the real button → voice → photo → HUD
  feedback loop on the physical glasses + phone pair once SDK access is
  available; BLE/Camera2/mic timing isn't fully simulatable.
- **Coverage target:** 80%+ on unit-testable logic (trigger detection,
  transport protocol, repository, transcript parsing). Integration/manual
  paths are covered by scripted manual test cases rather than a coverage
  percentage.

## Open Risks

- Rokid CXR SDK access is not yet obtained by the user; exact API surface
  for button events, mic-on-trigger, and HUD rendering may differ from
  assumptions above once real docs are available. Implementation plan should
  flag this as the first thing to validate.
- iOS companion app timeline and feasibility are unconfirmed; deferred
  entirely from this spec.
