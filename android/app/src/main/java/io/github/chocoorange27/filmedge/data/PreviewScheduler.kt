package io.github.chocoorange27.filmedge.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Port of `app/preview.js`: coalesces low-resolution (800 px) draft renders
 * while the user drags a slider and restores crisp (1600 px) previews 200 ms
 * after input settles.
 */
class PreviewScheduler(
    private val scope: CoroutineScope,
    private val render: suspend (quick: Boolean, isCurrent: () -> Boolean) -> Unit,
) {
    private var timerJob: Job? = null
    private var renderJob: Job? = null
    private var revision: Long = 0L
    private var adjusting: Boolean = false
    private var quickInFlight: Boolean = false
    private var pendingQuick: Boolean? = null

    fun cancel() {
        timerJob?.cancel()
        timerJob = null
        pendingQuick = null
        adjusting = false
        revision++
    }

    fun schedule(delayMs: Long = 80L) {
        cancel()
        val rev = revision
        timerJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (rev == revision) {
                launchRender(quick = false, expectedRevision = rev)
            }
        }
    }

    fun adjust() {
        timerJob?.cancel()
        if (!adjusting) {
            adjusting = true
            revision++
        }
        val rev = revision
        timerJob = scope.launch {
            delay(200L)
            if (rev == revision) {
                pendingQuick = false
                drainPending()
            }
        }
        pendingQuick = true
        drainPending()
    }

    private fun drainPending() {
        if (quickInFlight) return
        val nextQuick = pendingQuick ?: return
        pendingQuick = null
        val rev = revision
        if (!nextQuick) {
            adjusting = false
            launchRender(quick = false, expectedRevision = rev)
            return
        }
        quickInFlight = true
        renderJob = scope.launch {
            try {
                render(true) { rev == revision }
            } catch (e: CancellationException) {
                throw e
            } finally {
                quickInFlight = false
                drainPending()
            }
        }
    }

    private fun launchRender(quick: Boolean, expectedRevision: Long) {
        renderJob?.cancel()
        renderJob = scope.launch {
            render(quick) { expectedRevision == revision }
        }
    }
}
