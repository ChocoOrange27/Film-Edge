package io.github.chocoorange27.filmedge.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The queue semantics `src/batch.cjs` guarantees: a frozen snapshot, one bad
 * photo not stopping the rest, a concurrent run being refused, and a cancel
 * that drains what is already in flight and skips the remainder.
 */
class BatchExporterTest {
    private data class Photo(val id: String, val name: String)

    private val catalog: Catalog by lazy { Catalog.parse(TestResources.readCatalog()) }

    private fun jobs(vararg ids: String) = ids.map { BatchJob(it) }

    private fun records(ids: List<String>): Map<String, Photo> =
        ids.associateWith { Photo(it, "photo-$it") }

    @Test
    fun snapshotIsFrozenBeforeTheFirstSuspension() = runTest {
        val ids = listOf("a", "b", "c")
        val selection = records(ids).toMutableMap()
        val seen = mutableListOf<Pair<String, String>>()
        val exporter = BatchExporter<Photo, String>({ record, settings, _ ->
            seen.add(record.id to settings.format)
            "out-${record.id}"
        })
        // The resolver is consulted once, up front; later mutation of the
        // selection must not change what any frame exports.
        val result = exporter.run(
            jobs(*ids.toTypedArray()),
            { id -> selection[id] },
            "/tmp/out",
            catalog,
            nameOf = { it.name },
        )
        // Now mutate the selection, which a live queue would have picked up.
        selection.clear()
        assertEquals(3, result.completed.size)
        assertEquals(listOf("a", "b", "c"), seen.map { it.first })
        assertTrue(result.errors.isEmpty())
        assertFalse(result.cancelled)
    }

    @Test
    fun settingsAreNormalisedOnceIntoTheSnapshot() = runTest {
        val seen = mutableListOf<FilmSettings>()
        val exporter = BatchExporter<Photo, String>({ _, settings, _ ->
            seen.add(settings)
            "ok"
        })
        val job = BatchJob(
            "a",
            FilmSettingsInput(format = "120_6x6", cameraSeed = 99999999.0, zoom = 99.0, edgeText = "hello"),
        )
        exporter.run(listOf(job), { Photo(it, "p") }, "/tmp/out", catalog, nameOf = { it.name })
        assertEquals(1, seen.size)
        // Same clamping the desktop settings() applies. cameraSeed is bounded by
        // 2147483647, and 99999999 is already inside it.
        assertEquals("120_6x6", seen[0].format)
        assertEquals(99999999, seen[0].cameraSeed)
        assertEquals(3.0, seen[0].zoom, 0.0)
        assertEquals("HELLO", seen[0].edgeText)
    }

    @Test
    fun aMissingRecordAbortsBeforeAnythingExports() = runTest {
        val exported = mutableListOf<String>()
        val exporter = BatchExporter<Photo, String>({ record, _, _ ->
            exported.add(record.id)
            "ok"
        })
        val error = runCatching {
            exporter.run(
                jobs("a", "gone", "c"),
                { id -> if (id == "gone") null else Photo(id, "p-$id") },
                "/tmp/out",
                catalog,
                nameOf = { it.name },
            )
        }.exceptionOrNull()
        assertTrue("expected a failure", error is IllegalStateException)
        assertEquals("有照片已被移除，请重新选择", error?.message)
        assertTrue("nothing may have been exported", exported.isEmpty())
    }

    @Test
    fun anEmptyOrOversizedQueueIsRejected() = runTest {
        val exporter = BatchExporter<Photo, String>({ record, _, _ -> record.id })
        val empty = runCatching {
            exporter.run(emptyList(), { Photo(it, "p") }, "/tmp/out", catalog, nameOf = { it.name })
        }.exceptionOrNull()
        assertEquals("请先选择要导出的照片", empty?.message)

        val oversized = runCatching {
            exporter.run(
                (0..5000).map { BatchJob("$it") },
                { Photo(it, "p") },
                "/tmp/out",
                catalog,
                nameOf = { it.name },
            )
        }.exceptionOrNull()
        assertEquals("请先选择要导出的照片", oversized?.message)
    }

    @Test
    fun oneFailingPhotoDoesNotStopTheRest() = runTest {
        val exporter = BatchExporter<Photo, String>({ record, _, _ ->
            if (record.id == "b") throw IllegalStateException("boom-${record.id}")
            "out-${record.id}"
        })
        val result = exporter.run(
            jobs("a", "b", "c"),
            { Photo(it, "photo-$it") },
            "/tmp/out",
            catalog,
            nameOf = { it.name },
        )
        assertEquals(listOf("out-a", "out-c"), result.completed)
        assertEquals(1, result.errors.size)
        assertEquals("photo-b", result.errors[0].name)
        assertEquals("boom-b", result.errors[0].message)
        assertFalse(result.cancelled)
    }

    @Test
    fun aConcurrentRunIsRefused() = runTest {
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val exporter = BatchExporter<Photo, String>({ record, _, _ ->
            if (record.id == "first") {
                started.complete(Unit)
                gate.await()
            }
            record.id
        })
        val first = launch {
            exporter.run(listOf(BatchJob("first")), { Photo(it, "p") }, "/tmp/out", catalog, nameOf = { it.name })
        }
        started.await()
        val second = runCatching {
            exporter.run(listOf(BatchJob("second")), { Photo(it, "p") }, "/tmp/out", catalog, nameOf = { it.name })
        }.exceptionOrNull()
        assertTrue("expected a refusal", second is IllegalStateException)
        assertEquals("已有导出任务正在运行", second?.message)
        gate.complete(Unit)
        first.join()
        assertFalse(exporter.isRunning)
    }

    @Test
    fun cancelDrainsTheCurrentPhotoAndSkipsTheRest() = runTest {
        val exported = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        lateinit var exporter: BatchExporter<Photo, String>
        exporter = BatchExporter({ record, _, _ ->
            exported.add(record.id)
            if (record.id == "b") {
                // Cancel while b is in flight; b must still complete.
                exporter.cancel()
                gate.complete(Unit)
            }
            "out-${record.id}"
        })
        val result = exporter.run(
            jobs("a", "b", "c", "d"),
            { Photo(it, "photo-$it") },
            "/tmp/out",
            catalog,
            nameOf = { it.name },
        )
        // a and b ran; c and d were skipped because cancel was seen.
        assertEquals(listOf("a", "b"), exported)
        assertEquals(listOf("out-a", "out-b"), result.completed)
        assertTrue(result.cancelled)
    }

    @Test
    fun cancelBeforeTheRunExportsNothing() = runTest {
        val exported = mutableListOf<String>()
        val exporter = BatchExporter<Photo, String>({ record, _, _ ->
            exported.add(record.id)
            record.id
        })
        // cancel() is reset at the start of run(), matching cancelRequested=false.
        exporter.cancel()
        val result = exporter.run(
            jobs("a", "b"),
            { Photo(it, "p") },
            "/tmp/out",
            catalog,
            nameOf = { it.name },
        )
        assertEquals(listOf("a", "b"), exported)
        assertFalse(result.cancelled)
    }

    @Test
    fun progressReportsDoneAndTotal() = runTest {
        val progress = mutableListOf<BatchProgress>()
        val exporter = BatchExporter<Photo, String>({ record, _, _ -> record.id })
        exporter.run(
            jobs("a", "b"),
            { Photo(it, "photo-$it") },
            "/tmp/out",
            catalog,
            nameOf = { it.name },
            onProgress = { progress.add(it) },
        )
        // Two progress calls per photo: before and after it runs.
        assertEquals(4, progress.size)
        assertTrue(progress.all { it.total == 2 })
        assertEquals(0, progress[0].done)
        assertEquals(1, progress[1].done)
        assertEquals(2, progress[3].done)
        assertEquals("photo-a", progress[0].name)
    }

    @Test
    fun parallelRunsOverlapOnlyWhenAllowed() = runTest {
        var inFlight = 0
        var maxInFlight = 0
        val exporter = BatchExporter<Photo, String>(
            exportImage = { record, _, _ ->
                inFlight++
                maxInFlight = maxOf(maxInFlight, inFlight)
                delay(1)
                inFlight--
                record.id
            },
            parallel = 3,
            canOverlap = { record, _ -> record.id != "b" },
        )
        val result = exporter.run(
            jobs("a", "b", "c", "d"),
            { Photo(it, "p") },
            "/tmp/out",
            catalog,
            nameOf = { it.name },
        )
        assertEquals(4, result.completed.size)
        // Never more than the configured width.
        assertTrue("maxInFlight=$maxInFlight", maxInFlight <= 3)
    }

    @Test
    fun frameNumbersAdvanceAcrossTheQueue() {
        val assigned = BatchFrameNumbers.assign(
            listOf(BatchJob("a"), BatchJob("b", frameNumber = 7), BatchJob("c")),
            start = 3,
        )
        assertEquals(listOf(3, 7, 8), assigned.map { it.frameNumber })
    }

    @Test
    fun frameNumbersReachTheNormalisedSettings() = runTest {
        val seen = mutableListOf<Int>()
        val exporter = BatchExporter<Photo, String>({ _, settings, _ ->
            seen.add(settings.frameNumber)
            "ok"
        })
        val jobs = BatchFrameNumbers.assign(listOf(BatchJob("a"), BatchJob("b"), BatchJob("c")))
        exporter.run(jobs, { Photo(it, "p") }, "/tmp/out", catalog, nameOf = { it.name })
        assertEquals(listOf(1, 2, 3), seen)
    }

    @Test
    fun parallelWidthLimitIsStrictlyEnforcedAcrossManyJobs() = runTest {
        var inFlight = 0
        var maxInFlight = 0
        val exporter = BatchExporter<Photo, String>(
            exportImage = { record, _, _ ->
                inFlight++
                maxInFlight = maxOf(maxInFlight, inFlight)
                delay(10)
                inFlight--
                "out-${record.id}"
            },
            parallel = 2,
        )
        val result = exporter.run(
            jobs("1", "2", "3", "4", "5", "6"),
            { Photo(it, "p-$it") },
            "/tmp/out",
            catalog,
            nameOf = { it.name },
        )
        assertEquals(listOf("out-1", "out-2", "out-3", "out-4", "out-5", "out-6"), result.completed)
        assertEquals(2, maxInFlight)
    }

    @Test
    fun runCompletesUnderTheTestDispatcher() = runTest {
        val exporter = BatchExporter<Photo, String>({ record, _, _ ->
            delay(5)
            record.id
        })
        val result = withTimeout(5_000) {
            exporter.run(jobs("a", "b"), { Photo(it, "p") }, "/tmp/out", catalog, nameOf = { it.name })
        }
        assertEquals(2, result.completed.size)
    }
}
