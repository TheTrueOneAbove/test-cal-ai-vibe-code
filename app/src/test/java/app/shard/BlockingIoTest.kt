package app.shard

import app.shard.data.ai.blockingIo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class BlockingIoTest {

    @Test
    fun `work runs off the calling thread and errors of any kind reach the caller`() = runBlocking {
        val caller = Thread.currentThread()
        val worker = blockingIo { Thread.currentThread() }
        assertNotEquals(caller, worker)
        try {
            blockingIo<Unit> { throw StackOverflowError("boom") }
            fail("expected the error")
        } catch (e: StackOverflowError) {
            assertEquals("boom", e.message)
        }
    }

    @Test
    fun `cancelling returns at once and unblocks the work`() = runBlocking {
        val unblock = CountDownLatch(1)
        val started = CompletableDeferred<Unit>()
        var sawCancelled = false
        val cancelThread = CompletableDeferred<Thread>()
        val job = async {
            blockingIo(onCancel = { cancelThread.complete(Thread.currentThread()); unblock.countDown() }) { isCancelled ->
                started.complete(Unit)
                // A blocking read that only ends when the stream is closed.
                unblock.await(10, TimeUnit.SECONDS)
                sawCancelled = isCancelled()
            }
        }
        started.await()
        withTimeout(2_000) {
            job.cancel()
            job.join()
        }
        assertTrue(job.isCancelled)
        assertNotEquals("closing happens off the cancelling thread", Thread.currentThread(), cancelThread.await())
        Thread.sleep(100)
        assertTrue(sawCancelled)
    }
}
