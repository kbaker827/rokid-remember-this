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
