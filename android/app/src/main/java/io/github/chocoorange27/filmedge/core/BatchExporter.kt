package io.github.chocoorange27.filmedge.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.atomic.AtomicInteger

/** One queued photo, as the caller hands it in. */
data class BatchJob(
    val id: String,
    val settings: FilmSettingsInput? = null,
    val frameNumber: Int? = null,
)

/** A job resolved against the current selection, frozen before the first await. */
data class SnapshotJob<R>(
    val record: R,
    val settings: FilmSettings,
    val name: String,
    val index: Int,
)

data class BatchResult<T>(
    val completed: List<T>,
    val errors: List<BatchError>,
    val cancelled: Boolean,
    val outputDir: String,
)

data class BatchError(val name: String, val message: String)

data class BatchProgress(val done: Int, val total: Int, val name: String)

/**
 * Port of `src/batch.cjs` as a coroutine queue.
 *
 * The whole queue is resolved and copied before the first suspension point, so
 * selection changes and later edits cannot leak into another frame. `cancel()`
 * stops admitting new frames after the ones already in flight finish, which is
 * what the desktop version's trailing `await Promise.all(active)` does.
 */
class BatchExporter<R, T>(
    private val exportImage: suspend (R, FilmSettings, String) -> T,
    private val parallel: Int = 1,
    private val canOverlap: (R, FilmSettings) -> Boolean = { _, _ -> true },
) {
    private val mutex = Mutex()

    @Volatile
    private var running = false

    @Volatile
    private var cancelRequested = false

    val isRunning: Boolean get() = running

    fun cancel() {
        cancelRequested = true
    }

    /**
     * [resolveRecord] returns null when a photo has been removed since the
     * selection was made, which aborts the whole run before anything is
     * exported, exactly as the desktop version does.
     *
     * [nameOf] labels a record for progress and errors; the desktop version
     * reads `record.name`.
     */
    suspend fun run(
        jobs: List<BatchJob>,
        resolveRecord: (String) -> R?,
        directory: String,
        catalog: Catalog,
        nameOf: (R) -> String = { it.toString() },
        onProgress: (BatchProgress) -> Unit = {},
    ): BatchResult<T> {
        if (!mutex.tryLock()) throw IllegalStateException("已有导出任务正在运行")
        try {
            if (jobs.isEmpty() || jobs.size > 5000) throw IllegalStateException("请先选择要导出的照片")
            // Resolve and copy the entire queue before the first asynchronous step.
            val snapshot = jobs.mapIndexed { index, job ->
                val record: R = resolveRecord(job.id)
                    ?: throw IllegalStateException("有照片已被移除，请重新选择")
                val input = if (job.frameNumber != null) {
                    (job.settings ?: FilmSettingsInput()).copy(frameNumber = job.frameNumber.toDouble())
                } else {
                    job.settings
                }
                SnapshotJob(record, FilmSettingsRules.normalize(input, catalog), nameOf(record), index)
            }
            running = true
            cancelRequested = false
            return coroutineScope { drain(snapshot, directory, onProgress) }
        } finally {
            running = false
            mutex.unlock()
        }
    }

    private suspend fun drain(
        snapshot: List<SnapshotJob<R>>,
        directory: String,
        onProgress: (BatchProgress) -> Unit,
    ): BatchResult<T> = coroutineScope {
        val completed = arrayOfNulls<Any>(snapshot.size)
        val errors = arrayOfNulls<BatchError>(snapshot.size)
        val done = AtomicInteger(0)
        fun progress(name: String) = onProgress(BatchProgress(done.get(), snapshot.size, name))

        val active = LinkedHashSet<Deferred<Unit>>()

        suspend fun exportOne(job: SnapshotJob<R>) {
            progress(job.name)
            try {
                completed[job.index] = exportImage(job.record, job.settings, directory)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                errors[job.index] = BatchError(job.name, error.message ?: error.toString())
            }
            done.incrementAndGet()
            progress(job.name)
        }

        var i = 0
        while (i < snapshot.size && !cancelRequested) {
            val job = snapshot[i]
            val overlap = parallel > 1 && canOverlap(job.record, job.settings)
            if (!overlap) {
                // A non-overlapping job waits for everything before it.
                active.awaitAll()
                active.clear()
            } else if (active.size >= parallel) {
                // Wait for the first of the in-flight jobs to finish, then drop completed ones.
                select { active.forEach { deferred -> deferred.onAwait { } } }
                active.removeAll { it.isCompleted }
            }
            if (cancelRequested) break
            active.add(async { exportOne(job) })
            if (!overlap) {
                active.awaitAll()
                active.clear()
            }
            i++
        }
        active.awaitAll()
        active.clear()

        @Suppress("UNCHECKED_CAST")
        BatchResult(
            completed = completed.filterNotNull().map { it as T },
            errors = errors.filterNotNull(),
            cancelled = cancelRequested,
            outputDir = directory,
        )
    }
}

/**
 * The batch frame-number helper: each photo without an explicit number takes
 * the next free frame, and an explicit number moves the cursor past itself so
 * the following photos continue the roll instead of colliding with it.
 */
object BatchFrameNumbers {
    fun assign(jobs: List<BatchJob>, start: Int = 1): List<BatchJob> {
        var next = start
        return jobs.map { job ->
            val frame = job.frameNumber ?: next
            next = frame + 1
            if (frame == job.frameNumber) job else job.copy(frameNumber = frame)
        }
    }
}
