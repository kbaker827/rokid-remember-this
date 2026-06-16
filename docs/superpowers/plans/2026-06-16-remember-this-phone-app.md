# Remember This — Phone Companion App Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the phone-side companion app's full pipeline — receive a
chunked photo+audio transfer, caption/transcribe it, store it with
graceful-degradation/retry semantics, and expose a searchable timeline UI —
entirely testable without the physical glasses or Rokid SDK.

**Architecture:** Single Android module (`phone-app`), Kotlin, MVVM-ish
layering: `bluetooth` (wire protocol, transport abstraction) →
`capture` (orchestrator) → `ai` (captioning/transcription interfaces) →
`data` (Room repository) → `retry` (WorkManager) → `ui` (Compose). The real
`android.bluetooth.BluetoothServerSocket` and the real Rokid glasses app are
explicitly out of scope here (see spec's Open Risks) — `bluetooth` depends on
a `TransferChannel` interface, tested via an in-memory loopback
implementation. Wiring a real `BluetoothServerSocket` implementation of that
interface is a follow-up plan once SDK/hardware access is confirmed.

**Tech Stack:** Kotlin, Android Gradle Plugin, Room, WorkManager, Jetpack
Compose, JUnit4, MockK, Robolectric (for Room/WorkManager tests).

---

## Task 1: Project Scaffolding

**Files:**
- Create: `phone-app/build.gradle.kts`
- Create: `phone-app/src/main/AndroidManifest.xml`
- Create: `settings.gradle.kts`
- Create: `build.gradle.kts` (root)

- [ ] **Step 1: Create root Gradle files**

`build.gradle.kts` (root):
```kotlin
plugins {
    id("com.android.application") version "8.5.0" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
}
```

`settings.gradle.kts`:
```kotlin
rootProject.name = "remember-this"
include(":phone-app")
```

- [ ] **Step 2: Create the phone-app module build file**

`phone-app/build.gradle.kts`:
```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.kapt")
}

android {
    namespace = "com.rokidrememberthis.phone"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.rokidrememberthis.phone"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }

    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.compose.ui:ui:1.6.8")
    implementation("androidx.compose.material3:material3:1.2.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("io.mockk:mockk:1.13.11")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.work:work-testing:2.9.1")
    testImplementation("kotlinx-coroutines-test:1.8.1")
}
```

- [ ] **Step 3: Create the manifest**

`phone-app/src/main/AndroidManifest.xml`:
```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
    <application android:label="Remember This">
        <activity android:name=".ui.MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
```

- [ ] **Step 4: Verify the build configures cleanly**

Run: `gradlew.bat :phone-app:tasks` (Windows) from the repo root.
Expected: Gradle lists module tasks without configuration errors. (No tests
exist yet, so this just confirms the module wires up.)

- [ ] **Step 5: Commit**

```bash
git add settings.gradle.kts build.gradle.kts phone-app/build.gradle.kts phone-app/src/main/AndroidManifest.xml
git commit -m "chore: scaffold phone-app Android module"
```

---

## Task 2: Wire Protocol (chunked transfer messages)

**Files:**
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/bluetooth/WireMessage.kt`
- Test: `phone-app/src/test/java/com/rokidrememberthis/phone/bluetooth/WireMessageTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.rokidrememberthis.phone.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.MessageDigest

class WireMessageTest {

    @Test
    fun `chunk checksum matches sha256 of payload`() {
        val payload = byteArrayOf(1, 2, 3, 4)
        val chunk = Chunk(index = 0, total = 1, payload = payload)

        val expected = MessageDigest.getInstance("SHA-256").digest(payload)
        assertEquals(expected.toList(), chunk.checksum.toList())
    }

    @Test
    fun `chunk verify returns false when payload is corrupted`() {
        val chunk = Chunk(index = 0, total = 1, payload = byteArrayOf(1, 2, 3, 4))
        val corrupted = chunk.copy(payload = byteArrayOf(9, 9, 9, 9))

        assertEquals(false, corrupted.verify())
    }

    @Test
    fun `chunk verify returns true for untouched chunk`() {
        val chunk = Chunk(index = 0, total = 1, payload = byteArrayOf(1, 2, 3, 4))
        assertEquals(true, chunk.verify())
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.WireMessageTest"`
Expected: FAIL — `Chunk` is unresolved.

- [ ] **Step 3: Write minimal implementation**

```kotlin
package com.rokidrememberthis.phone.bluetooth

import java.security.MessageDigest

/**
 * One chunk of a chunked binary transfer (photo or audio bytes).
 * `checksum` is computed at construction time from `payload` and is what
 * gets sent over the wire; `verify()` recomputes it on the receiving side
 * to detect corruption from a partial/garbled transfer.
 */
data class Chunk(
    val index: Int,
    val total: Int,
    val payload: ByteArray,
) {
    val checksum: ByteArray = sha256(payload)

    fun verify(): Boolean = sha256(payload).contentEquals(checksum)

    private companion object {
        fun sha256(bytes: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(bytes)
    }
}

/** Metadata sent alongside the chunked photo+audio transfer. */
data class CapturePackage(
    val captureId: String,
    val capturedAtEpochMillis: Long,
    val photoChunkCount: Int,
    val audioChunkCount: Int,
)
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.WireMessageTest"`
Expected: PASS (3 tests).

- [ ] **Step 5: Commit**

```bash
git add phone-app/src/main/java/com/rokidrememberthis/phone/bluetooth/WireMessage.kt phone-app/src/test/java/com/rokidrememberthis/phone/bluetooth/WireMessageTest.kt
git commit -m "feat: add chunked transfer wire protocol with checksums"
```

---

## Task 3: Chunked Transfer Protocol + Loopback Transport

**Files:**
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/bluetooth/TransferChannel.kt`
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/bluetooth/ChunkedTransferProtocol.kt`
- Test: `phone-app/src/test/java/com/rokidrememberthis/phone/bluetooth/ChunkedTransferProtocolTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.rokidrememberthis.phone.bluetooth

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.util.LinkedList

/** In-memory loopback channel standing in for a real BluetoothServerSocket. */
class LoopbackChannel : TransferChannel {
    val sent = LinkedList<Chunk>()
    private val toReceive = LinkedList<Chunk>()

    fun enqueueIncoming(chunks: List<Chunk>) = toReceive.addAll(chunks)

    override suspend fun send(chunk: Chunk) {
        sent.add(chunk)
    }

    override suspend fun receive(): Chunk =
        toReceive.poll() ?: error("no more chunks queued")
}

class ChunkedTransferProtocolTest {

    @Test
    fun `sendBytes splits payload into 4KB chunks with correct total`() = runBlocking {
        val channel = LoopbackChannel()
        val protocol = ChunkedTransferProtocol(channel)
        val payload = ByteArray(10_000) { it.toByte() }

        protocol.sendBytes(payload)

        assertArrayEquals(intArrayOf(0, 1, 2), channel.sent.map { it.index }.toIntArray())
        assert(channel.sent.all { it.total == 3 })
    }

    @Test
    fun `receiveBytes reassembles chunks back into original payload`() = runBlocking {
        val channel = LoopbackChannel()
        val protocol = ChunkedTransferProtocol(channel)
        val original = ByteArray(10_000) { it.toByte() }
        val chunks = ChunkedTransferProtocol.split(original)
        channel.enqueueIncoming(chunks)

        val result = protocol.receiveBytes(expectedChunks = chunks.size)

        assertArrayEquals(original, result)
    }

    @Test
    fun `receiveBytes throws if a chunk fails checksum verification`() = runBlocking {
        val channel = LoopbackChannel()
        val protocol = ChunkedTransferProtocol(channel)
        val chunks = ChunkedTransferProtocol.split(ByteArray(10) { it.toByte() })
        val corrupted = chunks[0].copy(payload = byteArrayOf(0, 0, 0))
        channel.enqueueIncoming(listOf(corrupted) + chunks.drop(1))

        try {
            protocol.receiveBytes(expectedChunks = chunks.size)
            error("expected ChecksumMismatchException")
        } catch (e: ChecksumMismatchException) {
            assertEquals(0, e.chunkIndex)
        }
    }
}
```

(`assertEquals` needs the matching import — add
`import org.junit.Assert.assertEquals` alongside `assertArrayEquals`.)

- [ ] **Step 2: Run test to verify it fails**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.ChunkedTransferProtocolTest"`
Expected: FAIL — `TransferChannel`, `ChunkedTransferProtocol`,
`ChecksumMismatchException` unresolved.

- [ ] **Step 3: Write minimal implementation**

```kotlin
package com.rokidrememberthis.phone.bluetooth

/**
 * Abstraction over "however bytes get from the glasses to the phone."
 * Production code implements this against android.bluetooth.BluetoothSocket
 * (follow-up plan, requires real hardware to validate). Tests use
 * LoopbackChannel.
 */
interface TransferChannel {
    suspend fun send(chunk: Chunk)
    suspend fun receive(): Chunk
}

class ChecksumMismatchException(val chunkIndex: Int) :
    Exception("Chunk $chunkIndex failed checksum verification")

class ChunkedTransferProtocol(private val channel: TransferChannel) {

    suspend fun sendBytes(payload: ByteArray) {
        for (chunk in split(payload)) {
            channel.send(chunk)
        }
    }

    /** Re-requests are handled by the caller's retry loop in a real
     * transport; for the loopback/in-process case there's nothing to
     * resend from, so a checksum failure here surfaces immediately as an
     * exception for the caller to handle (matches the spec's "request
     * re-send of that chunk" behavior at the transport-implementation
     * level, which a real BluetoothSocket implementation will act on). */
    suspend fun receiveBytes(expectedChunks: Int): ByteArray {
        val received = arrayOfNulls<Chunk>(expectedChunks)
        repeat(expectedChunks) {
            val chunk = channel.receive()
            if (!chunk.verify()) throw ChecksumMismatchException(chunk.index)
            received[chunk.index] = chunk
        }
        return received.filterNotNull()
            .sortedBy { it.index }
            .fold(ByteArray(0)) { acc, c -> acc + c.payload }
    }

    companion object {
        private const val CHUNK_SIZE = 4096

        fun split(payload: ByteArray): List<Chunk> {
            val total = (payload.size + CHUNK_SIZE - 1) / CHUNK_SIZE
            return (0 until total).map { i ->
                val start = i * CHUNK_SIZE
                val end = minOf(start + CHUNK_SIZE, payload.size)
                Chunk(index = i, total = total, payload = payload.copyOfRange(start, end))
            }
        }
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.ChunkedTransferProtocolTest"`
Expected: PASS (3 tests).

- [ ] **Step 5: Commit**

```bash
git add phone-app/src/main/java/com/rokidrememberthis/phone/bluetooth/TransferChannel.kt phone-app/src/main/java/com/rokidrememberthis/phone/bluetooth/ChunkedTransferProtocol.kt phone-app/src/test/java/com/rokidrememberthis/phone/bluetooth/ChunkedTransferProtocolTest.kt
git commit -m "feat: add chunked transfer protocol with checksum verification over a loopback-testable channel"
```

---

## Task 4: Transcript Parsing (strip trigger phrase)

**Files:**
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/transcript/TranscriptParser.kt`
- Test: `phone-app/src/test/java/com/rokidrememberthis/phone/transcript/TranscriptParserTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.rokidrememberthis.phone.transcript

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptParserTest {

    @Test
    fun `extracts note after trigger phrase and comma`() {
        val result = TranscriptParser.extractNote(
            "remember this, great sunset over the lake"
        )
        assertEquals("great sunset over the lake", result)
    }

    @Test
    fun `extracts note after trigger phrase with no comma`() {
        val result = TranscriptParser.extractNote("remember this great sunset")
        assertEquals("great sunset", result)
    }

    @Test
    fun `returns empty string when only trigger phrase was said`() {
        val result = TranscriptParser.extractNote("remember this")
        assertEquals("", result)
    }

    @Test
    fun `is case insensitive on the trigger phrase`() {
        val result = TranscriptParser.extractNote("Remember This, lunch with Sam")
        assertEquals("lunch with Sam", result)
    }

    @Test
    fun `returns whole transcript when trigger phrase is missing`() {
        val result = TranscriptParser.extractNote("just some unrelated speech")
        assertEquals("just some unrelated speech", result)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.TranscriptParserTest"`
Expected: FAIL — `TranscriptParser` unresolved.

- [ ] **Step 3: Write minimal implementation**

```kotlin
package com.rokidrememberthis.phone.transcript

object TranscriptParser {
    private const val TRIGGER_PHRASE = "remember this"

    fun extractNote(rawTranscript: String): String {
        val trimmed = rawTranscript.trim()
        val lower = trimmed.lowercase()
        val triggerIndex = lower.indexOf(TRIGGER_PHRASE)
        if (triggerIndex == -1) return trimmed

        val afterTrigger = trimmed.substring(triggerIndex + TRIGGER_PHRASE.length)
        return afterTrigger.trimStart(',', ' ').trim()
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.TranscriptParserTest"`
Expected: PASS (5 tests).

- [ ] **Step 5: Commit**

```bash
git add phone-app/src/main/java/com/rokidrememberthis/phone/transcript/TranscriptParser.kt phone-app/src/test/java/com/rokidrememberthis/phone/transcript/TranscriptParserTest.kt
git commit -m "feat: add transcript parser to extract user note from trigger phrase"
```

---

## Task 5: Room Storage (Entry entity, DAO, Repository)

**Files:**
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/data/EntryEntity.kt`
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/data/EntryDao.kt`
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/data/AppDatabase.kt`
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/data/EntryRepository.kt`
- Test: `phone-app/src/test/java/com/rokidrememberthis/phone/data/EntryRepositoryTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.rokidrememberthis.phone.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EntryRepositoryTest {

    private fun newRepository(): EntryRepository {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        return EntryRepository(db.entryDao())
    }

    @Test
    fun `saved entry is retrievable and marked needs_caption when caption missing`() = runBlocking {
        val repo = newRepository()
        val entry = NewEntry(
            captureId = "abc123",
            capturedAtEpochMillis = 1_000L,
            photoPath = "/data/photos/abc123.jpg",
            aiCaption = null,
            tags = emptyList(),
            userNote = "great sunset",
            rawTranscript = "remember this, great sunset",
        )

        repo.save(entry)
        val entries = repo.observeAll().first()

        assertEquals(1, entries.size)
        assertEquals("great sunset", entries[0].userNote)
        assertTrue(entries[0].needsCaption)
    }

    @Test
    fun `entry with caption is not marked needs_caption`() = runBlocking {
        val repo = newRepository()
        repo.save(
            NewEntry(
                captureId = "def456",
                capturedAtEpochMillis = 2_000L,
                photoPath = "/data/photos/def456.jpg",
                aiCaption = "A sunset over a lake",
                tags = listOf("sunset", "lake"),
                userNote = "",
                rawTranscript = "remember this",
            )
        )

        val entries = repo.observeAll().first()
        assertEquals(false, entries[0].needsCaption)
    }

    @Test
    fun `search matches caption text`() = runBlocking {
        val repo = newRepository()
        repo.save(
            NewEntry("a", 1L, "/p/a.jpg", "A sunset over a lake", listOf("sunset"), "", "remember this")
        )
        repo.save(
            NewEntry("b", 2L, "/p/b.jpg", "A cat on a windowsill", listOf("cat"), "", "remember this")
        )

        val results = repo.search("sunset").first()

        assertEquals(1, results.size)
        assertEquals("a", results[0].captureId)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.EntryRepositoryTest"`
Expected: FAIL — `EntryEntity`/`EntryDao`/`AppDatabase`/`EntryRepository`/`NewEntry` unresolved.

- [ ] **Step 3: Write minimal implementation**

```kotlin
// EntryEntity.kt
package com.rokidrememberthis.phone.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "entries")
data class EntryEntity(
    @PrimaryKey val captureId: String,
    val capturedAtEpochMillis: Long,
    val photoPath: String,
    val aiCaption: String?,
    val tagsCsv: String,
    val userNote: String,
    val rawTranscript: String,
    val needsCaption: Boolean,
)
```

```kotlin
// EntryDao.kt
package com.rokidrememberthis.phone.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EntryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: EntryEntity)

    @Query("SELECT * FROM entries ORDER BY capturedAtEpochMillis DESC")
    fun observeAll(): Flow<List<EntryEntity>>

    @Query(
        "SELECT * FROM entries WHERE aiCaption LIKE '%' || :query || '%' " +
        "OR tagsCsv LIKE '%' || :query || '%' OR userNote LIKE '%' || :query || '%' " +
        "OR rawTranscript LIKE '%' || :query || '%' ORDER BY capturedAtEpochMillis DESC"
    )
    fun search(query: String): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries WHERE needsCaption = 1")
    suspend fun findNeedingCaption(): List<EntryEntity>

    @Query("UPDATE entries SET aiCaption = :caption, tagsCsv = :tagsCsv, needsCaption = 0 WHERE captureId = :captureId")
    suspend fun updateCaption(captureId: String, caption: String, tagsCsv: String)
}
```

```kotlin
// AppDatabase.kt
package com.rokidrememberthis.phone.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [EntryEntity::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun entryDao(): EntryDao
}
```

```kotlin
// EntryRepository.kt
package com.rokidrememberthis.phone.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Input for a newly-captured entry, before/without AI processing applied. */
data class NewEntry(
    val captureId: String,
    val capturedAtEpochMillis: Long,
    val photoPath: String,
    val aiCaption: String?,
    val tags: List<String>,
    val userNote: String,
    val rawTranscript: String,
)

data class Entry(
    val captureId: String,
    val capturedAtEpochMillis: Long,
    val photoPath: String,
    val aiCaption: String?,
    val tags: List<String>,
    val userNote: String,
    val rawTranscript: String,
    val needsCaption: Boolean,
)

private fun EntryEntity.toEntry() = Entry(
    captureId, capturedAtEpochMillis, photoPath, aiCaption,
    tagsCsv.split(",").filter { it.isNotBlank() }, userNote, rawTranscript, needsCaption,
)

class EntryRepository(private val dao: EntryDao) {

    suspend fun save(entry: NewEntry) {
        dao.insert(
            EntryEntity(
                captureId = entry.captureId,
                capturedAtEpochMillis = entry.capturedAtEpochMillis,
                photoPath = entry.photoPath,
                aiCaption = entry.aiCaption,
                tagsCsv = entry.tags.joinToString(","),
                userNote = entry.userNote,
                rawTranscript = entry.rawTranscript,
                needsCaption = entry.aiCaption == null,
            )
        )
    }

    suspend fun applyCaption(captureId: String, caption: String, tags: List<String>) {
        dao.updateCaption(captureId, caption, tags.joinToString(","))
    }

    suspend fun entriesNeedingCaption(): List<Entry> =
        dao.findNeedingCaption().map { it.toEntry() }

    fun observeAll(): Flow<List<Entry>> = dao.observeAll().map { list -> list.map { it.toEntry() } }

    fun search(query: String): Flow<List<Entry>> = dao.search(query).map { list -> list.map { it.toEntry() } }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.EntryRepositoryTest"`
Expected: PASS (3 tests).

- [ ] **Step 5: Commit**

```bash
git add phone-app/src/main/java/com/rokidrememberthis/phone/data phone-app/src/test/java/com/rokidrememberthis/phone/data
git commit -m "feat: add Room-backed entry storage with search and needs-caption tracking"
```

---

## Task 6: AI Services (Caption + Transcription interfaces)

**Files:**
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/ai/CaptionService.kt`
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/ai/TranscriptionService.kt`
- Test: `phone-app/src/test/java/com/rokidrememberthis/phone/ai/CaptionServiceTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.rokidrememberthis.phone.ai

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptionServiceTest {

    @Test
    fun `returns caption result when api client succeeds`() = runBlocking {
        val client = mockk<VisionApiClient>()
        coEvery { client.describeImage(any()) } returns
            VisionApiResult(caption = "A sunset over a lake", tags = listOf("sunset", "lake"))
        val service = CaptionService(client)

        val result = service.caption(ByteArray(10))

        assertEquals("A sunset over a lake", result?.caption)
        assertEquals(listOf("sunset", "lake"), result?.tags)
    }

    @Test
    fun `returns null when api client throws`() = runBlocking {
        val client = mockk<VisionApiClient>()
        coEvery { client.describeImage(any()) } throws RuntimeException("timeout")
        val service = CaptionService(client)

        val result = service.caption(ByteArray(10))

        assertNull(result)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.CaptionServiceTest"`
Expected: FAIL — `VisionApiClient`/`CaptionService`/`VisionApiResult` unresolved.

- [ ] **Step 3: Write minimal implementation**

```kotlin
// CaptionService.kt
package com.rokidrememberthis.phone.ai

data class VisionApiResult(val caption: String, val tags: List<String>)

/**
 * Thin boundary around whichever cloud vision API is configured (e.g.
 * Gemini). Production implementation wires in real HTTP + API key; not
 * part of this plan since it needs a real credential and is trivial once
 * an API key exists. Tests mock this interface.
 */
interface VisionApiClient {
    suspend fun describeImage(jpegBytes: ByteArray): VisionApiResult
}

/**
 * Captioning is an enhancement, never a hard dependency (spec: "No API
 * keys configured" must degrade, not crash) — any failure or missing
 * client returns null rather than throwing.
 */
class CaptionService(private val client: VisionApiClient?) {
    suspend fun caption(jpegBytes: ByteArray): VisionApiResult? {
        if (client == null) return null
        return try {
            client.describeImage(jpegBytes)
        } catch (e: Exception) {
            null
        }
    }
}
```

```kotlin
// TranscriptionService.kt
package com.rokidrememberthis.phone.ai

/** Thin boundary around the cloud STT API. Same degrade-on-failure contract
 * as CaptionService. Production HTTP implementation deferred until a real
 * STT API key exists. */
interface SpeechApiClient {
    suspend fun transcribe(pcmBytes: ByteArray): String
}

class TranscriptionService(private val client: SpeechApiClient?) {
    suspend fun transcribe(pcmBytes: ByteArray): String? {
        if (client == null) return null
        return try {
            client.transcribe(pcmBytes)
        } catch (e: Exception) {
            null
        }
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.CaptionServiceTest"`
Expected: PASS (2 tests).

- [ ] **Step 5: Commit**

```bash
git add phone-app/src/main/java/com/rokidrememberthis/phone/ai phone-app/src/test/java/com/rokidrememberthis/phone/ai
git commit -m "feat: add caption/transcription service boundaries with graceful degradation"
```

---

## Task 7: Capture Orchestrator

**Files:**
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/capture/CaptureProcessor.kt`
- Test: `phone-app/src/test/java/com/rokidrememberthis/phone/capture/CaptureProcessorTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.rokidrememberthis.phone.capture

import com.rokidrememberthis.phone.ai.CaptionService
import com.rokidrememberthis.phone.ai.TranscriptionService
import com.rokidrememberthis.phone.ai.VisionApiResult
import com.rokidrememberthis.phone.data.EntryDao
import com.rokidrememberthis.phone.data.EntryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

class CaptureProcessorTest {

    @Test
    fun `happy path saves entry with caption and parsed note`() = runBlocking {
        val dao = mockk<EntryDao>(relaxed = true)
        val repo = EntryRepository(dao)
        val captionService = mockk<CaptionService>()
        val transcriptionService = mockk<TranscriptionService>()
        coEvery { captionService.caption(any()) } returns
            VisionApiResult("A sunset over a lake", listOf("sunset"))
        coEvery { transcriptionService.transcribe(any()) } returns "remember this, great view"

        val processor = CaptureProcessor(repo, captionService, transcriptionService)
        processor.process(
            captureId = "c1",
            capturedAtEpochMillis = 123L,
            photoPath = "/p/c1.jpg",
            jpegBytes = ByteArray(4),
            pcmBytes = ByteArray(4),
        )

        coVerify {
            dao.insert(match {
                it.aiCaption == "A sunset over a lake" &&
                    it.userNote == "great view" &&
                    !it.needsCaption
            })
        }
    }

    @Test
    fun `degraded path saves entry with needsCaption true when caption service returns null`() = runBlocking {
        val dao = mockk<EntryDao>(relaxed = true)
        val repo = EntryRepository(dao)
        val captionService = mockk<CaptionService>()
        val transcriptionService = mockk<TranscriptionService>()
        coEvery { captionService.caption(any()) } returns null
        coEvery { transcriptionService.transcribe(any()) } returns null

        val processor = CaptureProcessor(repo, captionService, transcriptionService)
        processor.process(
            captureId = "c2",
            capturedAtEpochMillis = 456L,
            photoPath = "/p/c2.jpg",
            jpegBytes = ByteArray(4),
            pcmBytes = ByteArray(4),
        )

        coVerify {
            dao.insert(match { it.needsCaption && it.userNote == "" })
        }
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.CaptureProcessorTest"`
Expected: FAIL — `CaptureProcessor` unresolved.

- [ ] **Step 3: Write minimal implementation**

```kotlin
package com.rokidrememberthis.phone.capture

import com.rokidrememberthis.phone.ai.CaptionService
import com.rokidrememberthis.phone.ai.TranscriptionService
import com.rokidrememberthis.phone.data.EntryRepository
import com.rokidrememberthis.phone.data.NewEntry
import com.rokidrememberthis.phone.transcript.TranscriptParser
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async

/**
 * Orchestrates a single capture from raw bytes to a stored Entry: runs
 * captioning and transcription in parallel (data flow step 5 in the
 * spec), strips the trigger phrase from the transcript, and always saves
 * something even if both AI calls fail (data flow step 8 / error
 * handling: never lose a capture).
 */
class CaptureProcessor(
    private val repository: EntryRepository,
    private val captionService: CaptionService,
    private val transcriptionService: TranscriptionService,
) {
    suspend fun process(
        captureId: String,
        capturedAtEpochMillis: Long,
        photoPath: String,
        jpegBytes: ByteArray,
        pcmBytes: ByteArray,
    ) = coroutineScope {
        val captionDeferred = async { captionService.caption(jpegBytes) }
        val transcriptDeferred = async { transcriptionService.transcribe(pcmBytes) }

        val captionResult = captionDeferred.await()
        val rawTranscript = transcriptDeferred.await() ?: ""
        val note = if (rawTranscript.isNotBlank()) TranscriptParser.extractNote(rawTranscript) else ""

        repository.save(
            NewEntry(
                captureId = captureId,
                capturedAtEpochMillis = capturedAtEpochMillis,
                photoPath = photoPath,
                aiCaption = captionResult?.caption,
                tags = captionResult?.tags.orEmpty(),
                userNote = note,
                rawTranscript = rawTranscript,
            )
        )
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.CaptureProcessorTest"`
Expected: PASS (2 tests).

- [ ] **Step 5: Commit**

```bash
git add phone-app/src/main/java/com/rokidrememberthis/phone/capture phone-app/src/test/java/com/rokidrememberthis/phone/capture
git commit -m "feat: add capture orchestrator wiring captioning, transcription, and storage"
```

---

## Task 8: Retry Worker

**Files:**
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/retry/CaptionRetryWorker.kt`
- Test: `phone-app/src/test/java/com/rokidrememberthis/phone/retry/CaptionRetryWorkerTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.rokidrememberthis.phone.retry

import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.TestListenableWorkerBuilder
import com.rokidrememberthis.phone.ai.CaptionService
import com.rokidrememberthis.phone.ai.VisionApiResult
import com.rokidrememberthis.phone.data.Entry
import com.rokidrememberthis.phone.data.EntryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CaptionRetryWorkerTest {

    @Test
    fun `retries captioning for entries needing caption and applies result on success`() = runBlocking {
        val repository = mockk<EntryRepository>()
        val captionService = mockk<CaptionService>()
        val pendingEntry = Entry(
            captureId = "c1", capturedAtEpochMillis = 1L, photoPath = "/p/c1.jpg",
            aiCaption = null, tags = emptyList(), userNote = "", rawTranscript = "remember this",
            needsCaption = true,
        )
        coEvery { repository.entriesNeedingCaption() } returns listOf(pendingEntry)
        coEvery { captionService.caption(any()) } returns VisionApiResult("A dog in a park", listOf("dog"))
        coEvery { repository.applyCaption(any(), any(), any()) } returns Unit

        val worker = TestListenableWorkerBuilder<CaptionRetryWorker>(
            ApplicationProvider.getApplicationContext()
        ).build().also {
            it.repository = repository
            it.captionService = captionService
            it.photoBytesLoader = { ByteArray(4) }
        }

        worker.doWork()

        coVerify { repository.applyCaption("c1", "A dog in a park", listOf("dog")) }
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.CaptionRetryWorkerTest"`
Expected: FAIL — `CaptionRetryWorker` unresolved.

- [ ] **Step 3: Write minimal implementation**

```kotlin
package com.rokidrememberthis.phone.retry

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.rokidrememberthis.phone.ai.CaptionService
import com.rokidrememberthis.phone.data.EntryRepository

/**
 * Periodically retries captioning for entries saved with needsCaption=true
 * (e.g. saved while offline or during an API outage). Open vars so tests
 * can inject fakes via TestListenableWorkerBuilder without a DI framework.
 */
class CaptionRetryWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    lateinit var repository: EntryRepository
    lateinit var captionService: CaptionService
    lateinit var photoBytesLoader: (String) -> ByteArray

    override suspend fun doWork(): Result {
        val pending = repository.entriesNeedingCaption()
        for (entry in pending) {
            val jpegBytes = photoBytesLoader(entry.photoPath)
            val result = captionService.caption(jpegBytes) ?: continue
            repository.applyCaption(entry.captureId, result.caption, result.tags)
        }
        return Result.success()
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.CaptionRetryWorkerTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add phone-app/src/main/java/com/rokidrememberthis/phone/retry phone-app/src/test/java/com/rokidrememberthis/phone/retry
git commit -m "feat: add WorkManager retry worker for entries missing AI captions"
```

---

## Task 9: Timeline + Search UI

**Files:**
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/ui/TimelineViewModel.kt`
- Create: `phone-app/src/main/java/com/rokidrememberthis/phone/ui/TimelineScreen.kt`
- Test: `phone-app/src/test/java/com/rokidrememberthis/phone/ui/TimelineViewModelTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
package com.rokidrememberthis.phone.ui

import com.rokidrememberthis.phone.data.Entry
import com.rokidrememberthis.phone.data.EntryRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineViewModelTest {

    private val sunset = Entry("a", 2L, "/p/a.jpg", "A sunset", listOf("sunset"), "", "remember this", false)
    private val cat = Entry("b", 1L, "/p/b.jpg", "A cat", listOf("cat"), "", "remember this", false)

    @Test
    fun `shows all entries when query is blank`() = runTest {
        val repo = mockk<EntryRepository>()
        every { repo.observeAll() } returns flowOf(listOf(sunset, cat))
        every { repo.search(any()) } returns flowOf(emptyList())

        val viewModel = TimelineViewModel(repo)
        viewModel.setQuery("")

        assertEquals(listOf(sunset, cat), viewModel.visibleEntries.value)
    }

    @Test
    fun `delegates to search when query is non-blank`() = runTest {
        val repo = mockk<EntryRepository>()
        every { repo.observeAll() } returns flowOf(listOf(sunset, cat))
        every { repo.search("sunset") } returns flowOf(listOf(sunset))

        val viewModel = TimelineViewModel(repo)
        viewModel.setQuery("sunset")

        assertEquals(listOf(sunset), viewModel.visibleEntries.value)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.TimelineViewModelTest"`
Expected: FAIL — `TimelineViewModel` unresolved.

- [ ] **Step 3: Write minimal implementation**

```kotlin
// TimelineViewModel.kt
package com.rokidrememberthis.phone.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rokidrememberthis.phone.data.Entry
import com.rokidrememberthis.phone.data.EntryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class TimelineViewModel(private val repository: EntryRepository) : ViewModel() {
    private val _visibleEntries = MutableStateFlow<List<Entry>>(emptyList())
    val visibleEntries: StateFlow<List<Entry>> = _visibleEntries

    fun setQuery(query: String) {
        val source = if (query.isBlank()) repository.observeAll() else repository.search(query)
        viewModelScope.launch {
            source.collectLatest { _visibleEntries.value = it }
        }
    }
}
```

```kotlin
// TimelineScreen.kt
package com.rokidrememberthis.phone.ui

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column

@Composable
fun TimelineScreen(viewModel: TimelineViewModel) {
    var query by remember { mutableStateOf("") }
    val entries by viewModel.visibleEntries.collectAsState()

    Column {
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                viewModel.setQuery(it)
            },
            label = { Text("Search") },
        )
        LazyColumn {
            items(entries) { entry ->
                Text(entry.aiCaption ?: entry.userNote.ifBlank { "Uncaptioned moment" })
            }
        }
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.TimelineViewModelTest"`
Expected: PASS (2 tests).

- [ ] **Step 5: Commit**

```bash
git add phone-app/src/main/java/com/rokidrememberthis/phone/ui phone-app/src/test/java/com/rokidrememberthis/phone/ui
git commit -m "feat: add timeline/search UI backed by EntryRepository"
```

---

## Task 10: Full Pipeline Integration Test

**Files:**
- Test: `phone-app/src/test/java/com/rokidrememberthis/phone/IntegrationTest.kt`

- [ ] **Step 1: Write the integration test exercising the whole flow**

```kotlin
package com.rokidrememberthis.phone

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rokidrememberthis.phone.ai.CaptionService
import com.rokidrememberthis.phone.ai.TranscriptionService
import com.rokidrememberthis.phone.ai.VisionApiClient
import com.rokidrememberthis.phone.ai.VisionApiResult
import com.rokidrememberthis.phone.bluetooth.Chunk
import com.rokidrememberthis.phone.bluetooth.ChunkedTransferProtocol
import com.rokidrememberthis.phone.bluetooth.TransferChannel
import com.rokidrememberthis.phone.capture.CaptureProcessor
import com.rokidrememberthis.phone.data.AppDatabase
import com.rokidrememberthis.phone.data.EntryRepository
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.LinkedList

@RunWith(RobolectricTestRunner::class)
class IntegrationTest {

    private class LoopbackChannel : TransferChannel {
        private val queue = LinkedList<Chunk>()
        fun enqueue(chunks: List<Chunk>) = queue.addAll(chunks)
        override suspend fun send(chunk: Chunk) { queue.add(chunk) }
        override suspend fun receive(): Chunk = queue.poll() ?: error("no chunks queued")
    }

    @Test
    fun `simulated glasses transfer ends up as a searchable entry`() = runBlocking {
        // Simulate the glasses sending a photo over the wire protocol.
        val channel = LoopbackChannel()
        val protocol = ChunkedTransferProtocol(channel)
        val fakeJpeg = ByteArray(9000) { it.toByte() }
        val chunks = ChunkedTransferProtocol.split(fakeJpeg)
        channel.enqueue(chunks)
        val receivedJpeg = protocol.receiveBytes(expectedChunks = chunks.size)
        assertEquals(fakeJpeg.toList(), receivedJpeg.toList())

        // Process the received capture through the full pipeline.
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        val repository = EntryRepository(db.entryDao())

        val visionClient = mockk<VisionApiClient>()
        coEvery { visionClient.describeImage(any()) } returns
            VisionApiResult("A lakeside sunset", listOf("sunset", "lake"))
        val captionService = CaptionService(visionClient)
        val transcriptionService = TranscriptionService(client = null) // simulate no STT configured

        val processor = CaptureProcessor(repository, captionService, transcriptionService)
        processor.process(
            captureId = "integration-1",
            capturedAtEpochMillis = 999L,
            photoPath = "/data/photos/integration-1.jpg",
            jpegBytes = receivedJpeg,
            pcmBytes = ByteArray(0),
        )

        val results = repository.search("sunset").first()
        assertEquals(1, results.size)
        assertEquals("A lakeside sunset", results[0].aiCaption)
        assertEquals(false, results[0].needsCaption)
    }
}
```

- [ ] **Step 2: Run test to verify it passes**

Run: `gradlew.bat :phone-app:testDebugUnitTest --tests "*.IntegrationTest"`
Expected: PASS — confirms wire-protocol-receive → caption → store → search
works end-to-end without any real Bluetooth hardware or Rokid SDK.

- [ ] **Step 3: Run the full test suite**

Run: `gradlew.bat :phone-app:testDebugUnitTest`
Expected: All tests across Tasks 1–10 PASS.

- [ ] **Step 4: Commit**

```bash
git add phone-app/src/test/java/com/rokidrememberthis/phone/IntegrationTest.kt
git commit -m "test: add end-to-end integration test for capture pipeline"
```

---

## Follow-Up (separate plan, blocked on SDK access)

- Real Rokid CXR SDK glasses app: button-arm listener, Camera2 capture,
  AudioRecord, HUD feedback via Jetpack Compose, and a real
  `TransferChannel` implementation using `BluetoothSocket`/
  `BluetoothServerSocket` on both ends.
- Real `VisionApiClient`/`SpeechApiClient` HTTP implementations once API
  keys are available (interfaces from Task 6 are ready to receive them with
  no changes to calling code).
- On-device manual test pass per the spec's Testing section.
