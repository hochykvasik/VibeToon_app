package com.vibetoon

import com.vibetoon.domain.project.LiquifySaveQueue
import com.vibetoon.domain.project.PaintSaveBarrier
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CancellationException

class LiquifySaveQueueTest {
    private val target = LiquifySaveQueue.Target("project-a", 100001, "assets/frame-a.png")
    private val pixels = intArrayOf(0xFF102030.toInt(), 0x80402010.toInt(), 0, -1)

    // При восстановлении стека корутина может пробросить копию с исходным исключением в cause.
    private fun assertPropagated(expected: Throwable, actual: Throwable) {
        assertEquals(expected.message, actual.message)
        assertTrue(actual === expected || actual.cause === expected)
    }

    @Test fun queuedAndReturnedPixelsCannotMutateTheSnapshot() {
        val queue = LiquifySaveQueue()
        val input = pixels.copyOf()
        val snapshot = queue.enqueue(target, 2, 2, input, 7)
        input.fill(123)
        assertArrayEquals(pixels, snapshot.copyPixels())
        val exposed = snapshot.copyPixels()
        exposed.fill(456)
        assertArrayEquals(pixels, queue.latest(target)!!.copyPixels())
        assertEquals(7L, snapshot.generation)
        assertEquals(2, snapshot.width)
        assertEquals(2, snapshot.height)
    }

    @Test fun newestRevisionReplacesOnlyTheSameDrawing() {
        val queue = LiquifySaveQueue()
        val first = queue.enqueue(target, 2, 2, pixels, 7)
        val second = queue.enqueue(target, 1, 1, intArrayOf(42), 8)
        assertTrue(second.revision > first.revision)
        assertSame(second, queue.latest(target))
        assertEquals(1, queue.pending(target.projectId).size)
        assertArrayEquals(intArrayOf(42), queue.pending(target.projectId).single().copyPixels())
    }

    @Test fun failedWriteRetainsPixelsAndBlocksMetadataUntilRetrySucceeds() = runBlocking {
        val queue = LiquifySaveQueue()
        val snapshot = queue.enqueue(target, 2, 2, pixels, 7)
        var attempts = 0
        var metadataWrites = 0
        val disk = HashMap<LiquifySaveQueue.Target, IntArray>()
        suspend fun save(): Boolean = PaintSaveBarrier.save(
            paint = {
                queue.flush(target.projectId) { pending ->
                    attempts++
                    if (attempts == 1) false
                    else {
                        disk[pending.target] = pending.copyPixels()
                        true
                    }
                }
            },
            metadata = { metadataWrites++ }
        )
        assertFalse(save())
        assertEquals(0, metadataWrites)
        assertTrue(disk.isEmpty())
        assertSame(snapshot, queue.latest(target))
        assertTrue(save())
        assertEquals(2, attempts)
        assertEquals(1, metadataWrites)
        assertArrayEquals(pixels, disk.getValue(target))
        assertTrue(queue.pending(target.projectId).isEmpty())
    }

    @Test fun writerCancellationLeavesTheSnapshotPendingAndDoesNotPublishMetadata() = runBlocking {
        val queue = LiquifySaveQueue()
        val snapshot = queue.enqueue(target, 2, 2, pixels, 7)
        var metadataWrites = 0
        val cancelled = CancellationException("save cancelled")
        try {
            PaintSaveBarrier.save(paint = { queue.flush(target.projectId) { throw cancelled } }, metadata = { metadataWrites++ })
            fail("Cancellation must propagate")
        } catch (actual: CancellationException) { assertPropagated(cancelled, actual) }
        assertSame(snapshot, queue.latest(target))
        assertEquals(0, metadataWrites)
    }

    @Test fun successfulOldWriteCannotAcknowledgeANewerStroke() {
        val queue = LiquifySaveQueue()
        val writing = queue.enqueue(target, 2, 2, pixels, 7)
        val newer = queue.enqueue(target, 1, 1, intArrayOf(99), 8)
        assertFalse(queue.acknowledge(writing))
        assertSame(newer, queue.latest(target))
        assertTrue(queue.acknowledge(newer))
        assertNull(queue.latest(target))
        assertFalse(queue.acknowledge(writing))
    }

    @Test fun failedOldWriteLeavesTheNewerStrokeAvailableForRetry() = runBlocking {
        val queue = LiquifySaveQueue()
        val writing = queue.enqueue(target, 2, 2, pixels, 7)
        var metadataWrites = 0
        val failure = IOException("PNG publication failed")
        try {
            PaintSaveBarrier.save(paint = {
                queue.flush(target.projectId) { current ->
                    assertSame(writing, current)
                    queue.enqueue(target, 1, 1, intArrayOf(73), 8)
                    throw failure
                }
            }, metadata = { metadataWrites++ })
            fail("Writer failure must propagate")
        } catch (actual: IOException) { assertPropagated(failure, actual) }
        val retry = queue.latest(target)!!
        assertTrue(retry.revision > writing.revision)
        assertArrayEquals(intArrayOf(73), retry.copyPixels())
        assertFalse(queue.acknowledge(writing))
        assertEquals(0, metadataWrites)
    }

    @Test fun twoFramesOfOneLayerRemainIndependentWhenTheCurrentFrameChanges() {
        val queue = LiquifySaveQueue()
        val other = target.copy(file = "assets/frame-b.png")
        val a = queue.enqueue(target, 2, 2, pixels, 7)
        val b = queue.enqueue(other, 1, 1, intArrayOf(9), 11)
        assertEquals(setOf(target, other), queue.pending(target.projectId).map { it.target }.toSet())
        assertTrue(queue.acknowledge(a))
        assertSame(b, queue.latest(other))
        assertArrayEquals(intArrayOf(9), b.copyPixels())
    }

    @Test fun projectsWithMatchingLayerIdsAndPathsDoNotSharePendingWrites() {
        val queue = LiquifySaveQueue()
        val other = target.copy(projectId = "project-b")
        val a = queue.enqueue(target, 2, 2, pixels, 7)
        val b = queue.enqueue(other, 1, 1, intArrayOf(9), 7)
        assertEquals(listOf(a), queue.pending("project-a"))
        assertEquals(listOf(b), queue.pending("project-b"))
        assertTrue(queue.pending("project-c").isEmpty())
        assertTrue(queue.acknowledge(a))
        assertSame(b, queue.latest(other))
    }

    @Test fun remapPreservesSnapshotDataAndAcceptsTheOriginalAcknowledgement() {
        val queue = LiquifySaveQueue()
        val snapshot = queue.enqueue(target, 2, 2, pixels, 12)
        val movedTarget = target.copy(file = "assets/raster-new.png")
        queue.remap(target.projectId, target.layerId, target.file, movedTarget.file)
        assertNull(queue.latest(target))
        val moved = queue.latest(movedTarget)!!
        assertEquals(movedTarget, moved.target)
        assertEquals(snapshot.revision, moved.revision)
        assertEquals(snapshot.generation, moved.generation)
        assertEquals(snapshot.width, moved.width)
        assertEquals(snapshot.height, moved.height)
        assertArrayEquals(pixels, moved.copyPixels())
        assertTrue(queue.acknowledge(snapshot))
        assertTrue(queue.pending(target.projectId).isEmpty())
    }

    @Test fun remappingANewerPendingStrokeDoesNotLetAnOldWriteRemoveIt() {
        val queue = LiquifySaveQueue()
        val writing = queue.enqueue(target, 2, 2, pixels, 7)
        val newer = queue.enqueue(target, 1, 1, intArrayOf(18), 8)
        val movedTarget = target.copy(file = "assets/raster-new.png")
        queue.remap(target.projectId, target.layerId, target.file, movedTarget.file)
        assertFalse(queue.acknowledge(writing))
        val moved = queue.latest(movedTarget)!!
        assertEquals(newer.revision, moved.revision)
        assertArrayEquals(intArrayOf(18), moved.copyPixels())
        assertTrue(queue.acknowledge(newer))
        assertNull(queue.latest(movedTarget))
    }

    @Test fun remapKeepsANewerSnapshotAlreadyAtTheDestination() {
        val queue = LiquifySaveQueue()
        val old = queue.enqueue(target, 2, 2, pixels, 7)
        val destination = target.copy(file = "assets/raster-new.png")
        val newest = queue.enqueue(destination, 1, 1, intArrayOf(23), 8)
        queue.remap(target.projectId, target.layerId, target.file, destination.file)
        assertNull(queue.latest(target))
        assertSame(newest, queue.latest(destination))
        assertFalse(queue.acknowledge(old))
        assertEquals(1, queue.pending(target.projectId).size)
    }

    @Test fun remapReplacesAnOlderDestinationWithTheNewerSource() {
        val queue = LiquifySaveQueue()
        val destination = target.copy(file = "assets/raster-new.png")
        val oldDestination = queue.enqueue(destination, 1, 1, intArrayOf(23), 7)
        val newest = queue.enqueue(target, 2, 2, pixels, 8)
        queue.remap(target.projectId, target.layerId, target.file, destination.file)
        assertNull(queue.latest(target))
        assertEquals(newest.revision, queue.latest(destination)!!.revision)
        assertArrayEquals(pixels, queue.latest(destination)!!.copyPixels())
        assertFalse(queue.acknowledge(oldDestination))
        assertTrue(queue.acknowledge(newest))
    }

    @Test fun remapDoesNotAffectAnotherProjectOrLayerAndNoopRemapsKeepSnapshots() {
        val queue = LiquifySaveQueue()
        val a = queue.enqueue(target, 2, 2, pixels, 7)
        val otherProject = target.copy(projectId = "project-b")
        val b = queue.enqueue(otherProject, 1, 1, intArrayOf(4), 7)
        val otherLayer = target.copy(layerId = 100002)
        val c = queue.enqueue(otherLayer, 1, 1, intArrayOf(5), 7)
        queue.remap(target.projectId, target.layerId, target.file, target.file)
        assertSame(a, queue.latest(target))
        queue.remap(target.projectId, target.layerId, "missing.png", "unused.png")
        assertSame(a, queue.latest(target))
        queue.remap(target.projectId, target.layerId, target.file, "assets/new.png")
        assertSame(b, queue.latest(otherProject))
        assertSame(c, queue.latest(otherLayer))
    }

    @Test fun clearingAndReenqueuingCannotReuseARevisionOrAcceptAnOldAcknowledgement() {
        val queue = LiquifySaveQueue()
        val old = queue.enqueue(target, 2, 2, pixels, 7)
        queue.clear()
        assertNull(queue.latest(target))
        assertTrue(queue.pending(target.projectId).isEmpty())
        val fresh = queue.enqueue(target, 1, 1, intArrayOf(77), 7)
        assertTrue(fresh.revision > old.revision)
        assertFalse(queue.acknowledge(old))
        assertSame(fresh, queue.latest(target))
    }

    @Test fun invalidDimensionsIncludingIntegerOverflowCannotReplaceAValidSnapshot() {
        val queue = LiquifySaveQueue()
        val valid = queue.enqueue(target, 2, 2, pixels, 7)
        for ((width, height) in listOf(0 to 2, 2 to 0, -2 to 2, 2 to -2, 3 to 2,
            65536 to 65536, Int.MAX_VALUE to Int.MAX_VALUE)) {
            try {
                queue.enqueue(target, width, height, pixels, 8)
                fail("Invalid dimensions must be rejected for $width x $height")
            } catch (_: IllegalArgumentException) { }
            assertSame(valid, queue.latest(target))
        }
    }

    @Test fun aPendingListIsAnIndependentSnapshotOfTheQueue() {
        val queue = LiquifySaveQueue()
        val old = queue.enqueue(target, 2, 2, pixels, 7)
        val pending = queue.pending(target.projectId)
        queue.clear()
        queue.enqueue(target, 1, 1, intArrayOf(7), 8)
        assertEquals(listOf(old), pending)
        assertArrayEquals(pixels, pending.single().copyPixels())
    }

    @Test fun successfulWriteOfAnOldStrokeLeavesItsReplacementForTheNextPass() = runBlocking {
        val queue = LiquifySaveQueue()
        val writing = queue.enqueue(target, 2, 2, pixels, 7)
        var calls = 0
        assertFalse(queue.flush(target.projectId) { current ->
            assertSame(writing, current)
            calls++
            queue.enqueue(target, 1, 1, intArrayOf(91), 8)
            true
        })
        assertEquals(1, calls)
        val newer = queue.latest(target)!!
        assertTrue(newer.revision > writing.revision)
        assertTrue(queue.flush(target.projectId) { current ->
            assertSame(newer, current)
            assertArrayEquals(intArrayOf(91), current.copyPixels())
            true
        })
        assertNull(queue.latest(target))
    }

    @Test fun aFailureDoesNotPreventOtherDrawingsFromBeingSaved() = runBlocking {
        val queue = LiquifySaveQueue()
        val other = target.copy(file = "assets/frame-b.png")
        val failed = queue.enqueue(target, 2, 2, pixels, 7)
        val good = queue.enqueue(other, 1, 1, intArrayOf(27), 7)
        val attempted = ArrayList<Long>()
        assertFalse(queue.flush(target.projectId) { current ->
            attempted += current.revision
            current !== failed
        })
        assertEquals(listOf(failed.revision, good.revision), attempted)
        assertSame(failed, queue.latest(target))
        assertNull(queue.latest(other))
    }

    @Test fun cancelledAutosaveCommitsOnlyTheWriteAlreadyInProgress() = runBlocking {
        val queue = LiquifySaveQueue()
        val first = queue.enqueue(target, 2, 2, pixels, 7)
        val next = queue.enqueue(target.copy(layerId = 8), 2, 2, pixels, 9)
        val job = launch {
            val autosave = coroutineContext[kotlinx.coroutines.Job]!!
            queue.flush(target.projectId) { snapshot ->
                assertSame(first, snapshot)
                autosave.cancel()
                currentCoroutineContext().ensureActive()
                true
            }
        }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(listOf(next), queue.pending(target.projectId))
    }

    @Test fun cancellationAfterOneWriteRetainsTheInterruptedAndUnstartedSnapshots() = runBlocking {
        val queue = LiquifySaveQueue()
        val secondTarget = target.copy(file = "assets/frame-b.png")
        val thirdTarget = target.copy(file = "assets/frame-c.png")
        val first = queue.enqueue(target, 2, 2, pixels, 7)
        val second = queue.enqueue(secondTarget, 1, 1, intArrayOf(11), 8)
        val third = queue.enqueue(thirdTarget, 1, 1, intArrayOf(12), 9)
        val cancellation = CancellationException("cancel during second PNG")
        val attempted = ArrayList<Long>()
        try {
            queue.flush(target.projectId) { current ->
                attempted += current.revision
                if (current === second) throw cancellation
                true
            }
            fail("Cancellation must propagate")
        } catch (actual: CancellationException) { assertPropagated(cancellation, actual) }
        assertEquals(listOf(first.revision, second.revision), attempted)
        assertNull(queue.latest(target))
        assertSame(second, queue.latest(secondTarget))
        assertSame(third, queue.latest(thirdTarget))
        assertTrue(queue.flush(target.projectId) { true })
    }

    @Test fun shouldWriteCanDeferOneDrawingWithoutDroppingItOrBlockingOtherDrawings() = runBlocking {
        val queue = LiquifySaveQueue()
        val secondTarget = target.copy(file = "assets/frame-b.png")
        val deferred = queue.enqueue(target, 2, 2, pixels, 7)
        val other = queue.enqueue(secondTarget, 1, 1, intArrayOf(11), 8)
        val written = ArrayList<Long>()
        assertFalse(queue.flush(target.projectId, shouldWrite = { it !== deferred }) { current ->
            written += current.revision
            true
        })
        assertEquals(listOf(other.revision), written)
        assertSame(deferred, queue.latest(target))
        assertNull(queue.latest(secondTarget))
    }

    @Test fun staleEntriesInTheCapturedPassAreSkippedBeforeTheWriterStarts() = runBlocking {
        val queue = LiquifySaveQueue()
        val secondTarget = target.copy(file = "assets/frame-b.png")
        val first = queue.enqueue(target, 2, 2, pixels, 7)
        val oldSecond = queue.enqueue(secondTarget, 1, 1, intArrayOf(11), 8)
        val written = ArrayList<Long>()
        assertFalse(queue.flush(target.projectId) { current ->
            written += current.revision
            if (current === first) queue.enqueue(secondTarget, 1, 1, intArrayOf(39), 9)
            true
        })
        assertEquals(listOf(first.revision), written)
        assertTrue(queue.latest(secondTarget)!!.revision > oldSecond.revision)
        assertArrayEquals(intArrayOf(39), queue.latest(secondTarget)!!.copyPixels())
    }

    @Test fun aSnapshotSupersededByThePredicateIsCheckedAgainBeforeWriting() = runBlocking {
        val queue = LiquifySaveQueue()
        val first = queue.enqueue(target, 2, 2, pixels, 7)
        var writes = 0
        assertFalse(queue.flush(target.projectId, shouldWrite = {
            queue.enqueue(target, 1, 1, intArrayOf(88), 8)
            true
        }) {
            writes++
            true
        })
        assertEquals(0, writes)
        assertTrue(queue.latest(target)!!.revision > first.revision)
    }

    @Test fun remapDuringAWriteAllowsItsOriginalRevisionToBeAcknowledged() = runBlocking {
        val queue = LiquifySaveQueue()
        queue.enqueue(target, 2, 2, pixels, 7)
        val destination = target.copy(file = "assets/raster-version.png")
        assertTrue(queue.flush(target.projectId) {
            queue.remap(target.projectId, target.layerId, target.file, destination.file)
            true
        })
        assertNull(queue.latest(target))
        assertNull(queue.latest(destination))
    }

    @Test fun clearingAndReenqueuingDuringAWriteKeepsTheNewSessionSnapshot() = runBlocking {
        val queue = LiquifySaveQueue()
        val old = queue.enqueue(target, 2, 2, pixels, 7)
        val otherProject = target.copy(projectId = "project-b")
        val untouched = queue.enqueue(otherProject, 1, 1, intArrayOf(9), 7)
        assertTrue(queue.flush(target.projectId) { true })
        assertSame(untouched, queue.latest(otherProject))
        queue.enqueue(target, 2, 2, pixels, 8)
        assertFalse(queue.flush(target.projectId) {
            queue.clear()
            queue.enqueue(target, 1, 1, intArrayOf(101), 0)
            true
        })
        val fresh = queue.latest(target)!!
        assertTrue(fresh.revision > old.revision)
        assertArrayEquals(intArrayOf(101), fresh.copyPixels())
    }
}
