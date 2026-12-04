package io.github.chocoorange27.filmedge.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The coalescing behaviour of `app/preview.js`: an 800 px draft while a slider
 * moves, a 1600 px render once input settles, and stale work dropped.
 */
class PreviewSchedulerTest {

    private class Recorder {
        val calls = mutableListOf<Boolean>()
        val gate = CompletableDeferred<Unit>()
        var hold = false

        suspend fun render(quick: Boolean, isCurrent: () -> Boolean) {
            calls.add(quick)
            if (hold) gate.await()
            // A stale render must be told so and drop its result.
            if (!isCurrent()) calls.add(STALE)
        }

        companion object {
            const val STALE = true
        }
    }

    private fun scheduler(scope: kotlinx.coroutines.CoroutineScope, recorder: Recorder) =
        PreviewScheduler(scope) { quick, isCurrent -> recorder.render(quick, isCurrent) }

    // ---------------------------------------------------------------- schedule

    @Test
    fun scheduleRendersCrispAfterTheDelay() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        s.schedule(80L)
        advanceTimeBy(79L)
        assertTrue("nothing may render before the delay", recorder.calls.isEmpty())
        advanceTimeBy(2L)
        assertEquals(listOf(false), recorder.calls)
    }

    @Test
    fun scheduleWithNoDelayRendersImmediately() = runTest {
        val recorder = Recorder()
        scheduler(this, recorder).schedule(0L)
        advanceTimeBy(1L)
        assertEquals(listOf(false), recorder.calls)
    }

    @Test
    fun repeatedSchedulesCoalesceIntoOneRender() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        repeat(10) {
            s.schedule(80L)
            advanceTimeBy(10L)
        }
        advanceTimeBy(100L)
        assertEquals("only the last schedule may render", listOf(false), recorder.calls)
    }

    @Test
    fun aNewScheduleCancelsThePendingTimer() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        s.schedule(80L)
        advanceTimeBy(50L)
        s.schedule(80L)
        advanceTimeBy(60L)
        assertTrue("the first timer must not have fired", recorder.calls.isEmpty())
        advanceTimeBy(30L)
        assertEquals(listOf(false), recorder.calls)
    }

    @Test
    fun cancelDropsThePendingRender() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        s.schedule(80L)
        advanceTimeBy(40L)
        s.cancel()
        advanceTimeBy(200L)
        assertTrue("cancel must stop the render", recorder.calls.isEmpty())
    }

    // ------------------------------------------------------------------ adjust

    @Test
    fun adjustRendersADraftThenASettledCrispFrame() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        s.adjust()
        advanceTimeBy(1L)
        assertEquals("the draft renders at once", listOf(true), recorder.calls)
        advanceTimeBy(250L)
        assertEquals(listOf(true, false), recorder.calls)
    }

    @Test
    fun continuousAdjustsCoalesceIntoOneDraft() = runTest {
        val recorder = Recorder()
        recorder.hold = true
        val s = scheduler(this, recorder)
        // The first draft is held in flight while more adjusts arrive.
        s.adjust()
        advanceTimeBy(1L)
        assertEquals(1, recorder.calls.size)
        repeat(5) {
            s.adjust()
            advanceTimeBy(20L)
        }
        // Only one draft is in flight; the rest stay pending, not started.
        assertEquals(1, recorder.calls.size)
        recorder.gate.complete(Unit)
        advanceTimeBy(250L)
        // The held draft finishes, then the pending draft runs once more, then
        // the settled crisp frame: two drafts, one crisp.
        assertEquals(listOf(true, true, false), recorder.calls)
    }

    @Test
    fun theSettledRenderArrives200msAfterTheLastAdjust() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        s.adjust()
        advanceTimeBy(150L)
        s.adjust()
        advanceTimeBy(150L)
        // The first draft finished and a second was pending, so two drafts have
        // run; the settled timer restarted, so no crisp frame yet.
        assertEquals(listOf(true, true), recorder.calls)
        advanceTimeBy(100L)
        assertEquals(listOf(true, true, false), recorder.calls)
    }

    @Test
    fun cancelDuringAdjustDropsThePendingSettledRender() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        s.adjust()
        advanceTimeBy(1L)
        s.cancel()
        advanceTimeBy(500L)
        assertEquals("only the draft ran", listOf(true), recorder.calls)
    }

    @Test
    fun aStaleRenderIsToldItIsStale() = runTest {
        val seen = mutableListOf<Boolean>()
        val gate = CompletableDeferred<Unit>()
        val isCurrentDuring = mutableListOf<Boolean>()
        val s = PreviewScheduler(this) { quick, isCurrent ->
            seen.add(quick)
            isCurrentDuring.add(isCurrent())
            gate.await()
            isCurrentDuring.add(isCurrent())
        }
        s.schedule(0L)
        advanceTimeBy(1L)
        assertEquals(listOf(false), seen)
        assertTrue("current while it runs", isCurrentDuring[0])
        // A newer request bumps the revision, so the in-flight render must be
        // told its result is stale and drop it.
        s.cancel()
        gate.complete(Unit)
        advanceTimeBy(1L)
        assertFalse("stale after a newer request", isCurrentDuring[1])
    }

    @Test
    fun scheduleAfterAdjustRendersCrispOnly() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        s.adjust()
        advanceTimeBy(1L)
        s.schedule(0L)
        advanceTimeBy(10L)
        // The pending settled timer was cancelled by schedule(), so no second
        // crisp frame arrives 200 ms later.
        assertEquals(listOf(true, false), recorder.calls)
        advanceTimeBy(300L)
        assertEquals(listOf(true, false), recorder.calls)
    }

    @Test
    fun manySchedulesNeverStackRenders() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        repeat(50) { s.schedule(10L) }
        advanceTimeBy(500L)
        assertEquals(1, recorder.calls.size)
    }

    @Test
    fun aHeldRenderDoesNotBlockANewSchedule() = runTest {
        val recorder = Recorder()
        recorder.hold = true
        val s = scheduler(this, recorder)
        s.adjust()
        advanceTimeBy(1L)
        assertEquals(listOf(true), recorder.calls)
        // A discrete change arrives; the draft is cancelled and a crisp render
        // takes its place.
        s.schedule(0L)
        advanceTimeBy(1L)
        recorder.gate.complete(Unit)
        advanceTimeBy(10L)
        assertTrue("a crisp render must follow the draft", recorder.calls.contains(false))
    }

    @Test
    fun cancelIsIdempotent() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        s.cancel()
        s.cancel()
        s.schedule(0L)
        advanceTimeBy(1L)
        assertEquals(listOf(false), recorder.calls)
    }

    @Test
    fun aDelayedRenderStillHonoursTheDelay() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        s.schedule(220L)
        advanceTimeBy(219L)
        assertTrue(recorder.calls.isEmpty())
        advanceTimeBy(2L)
        assertEquals(listOf(false), recorder.calls)
    }

    @Test
    fun adjustAfterAScheduleReplacesThePendingCrispFrame() = runTest {
        val recorder = Recorder()
        val s = scheduler(this, recorder)
        s.schedule(80L)
        advanceTimeBy(10L)
        s.adjust()
        advanceTimeBy(1L)
        // The draft replaced the pending 80 ms crisp frame.
        assertEquals(listOf(true), recorder.calls)
        advanceTimeBy(250L)
        assertEquals(listOf(true, false), recorder.calls)
    }

    @Test
    fun noRenderRunsWhenNothingIsRequested() = runTest {
        val recorder = Recorder()
        scheduler(this, recorder)
        advanceTimeBy(1_000L)
        assertTrue(recorder.calls.isEmpty())
    }

    @Test
    fun aDelayInsideTheRenderDoesNotBreakTheSequence() = runTest {
        val order = mutableListOf<String>()
        val s = PreviewScheduler(this) { quick, _ ->
            order.add(if (quick) "draft" else "crisp")
            delay(30L)
            order.add(if (quick) "draft-done" else "crisp-done")
        }
        s.adjust()
        advanceTimeBy(500L)
        assertEquals(listOf("draft", "draft-done", "crisp", "crisp-done"), order)
    }
}
