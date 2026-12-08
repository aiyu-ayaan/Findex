package com.aiyu.findex.core.operation

import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aiyu.findex.core.model.ActiveOperation
import com.aiyu.findex.core.model.FailureReason
import com.aiyu.findex.core.model.FileOperation
import com.aiyu.findex.core.model.OperationProgress
import com.aiyu.findex.core.model.OperationResult
import com.aiyu.findex.core.service.FileOperationForegroundService
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class OperationManagerTest {
    /** Records service intents instead of starting the real (Hilt) service. */
    private class RecordingContext : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        val foreground: MutableList<Intent> = Collections.synchronizedList(mutableListOf())
        val plain = mutableListOf<Intent>()
        override fun startForegroundService(service: Intent): ComponentName? { foreground += service; return service.component }
        override fun startService(service: Intent): ComponentName? { plain += service; return service.component }
    }

    private val context = RecordingContext()
    private val manager = OperationManager(context)
    private fun copy(n: Int) = FileOperation.Copy(listOf("/a/$n"), "/b")

    @Test fun startsEmpty() {
        assertFalse(manager.hasPending())
        assertEquals(0, manager.pendingCount())
        assertNull(manager.poll())
        assertNull(manager.active.value)
    }

    @Test fun queueIsFirstInFirstOut() {
        val ops = (1..3).map(::copy)
        ops.forEach(manager::enqueue)
        assertEquals(3, manager.pendingCount())
        assertEquals(ops, List(3) { manager.poll() })
        assertFalse(manager.hasPending())
        assertNull(manager.poll())
    }

    @Test fun enqueueStartsForegroundService() {
        manager.enqueue(copy(1))
        manager.enqueue(copy(2))
        assertEquals(2, context.foreground.size)
        context.foreground.forEach {
            assertEquals(FileOperationForegroundService.ACTION_START, it.action)
            assertEquals(FileOperationForegroundService::class.java.name, it.component?.className)
        }
        assertTrue("cancel was not asked for", context.plain.isEmpty())
    }

    @Test fun cancelSendsCancelToService() {
        manager.cancelCurrent()
        assertEquals(FileOperationForegroundService.ACTION_CANCEL, context.plain.single().action)
        assertTrue(context.foreground.isEmpty())
    }

    @Test fun enqueueFromManyThreadsLosesNothing() {
        val threads = (0 until 8).map { t -> thread { repeat(250) { manager.enqueue(copy(t * 1000 + it)) } } }
        threads.forEach { it.join() }
        assertEquals(2000, manager.pendingCount())
        assertEquals(2000, context.foreground.size)
        val polled = generateSequence { manager.poll() }.toList()
        assertEquals(2000, polled.map { it.id }.toSet().size)
    }

    @Test fun activeOperationIsPublished() {
        val op = copy(1)
        val active = ActiveOperation(op, OperationProgress(op.id, "1", processedBytes = 5, totalBytes = 10))
        manager.publish(active)
        assertEquals(active, manager.active.value)
        assertEquals(0.5f, manager.active.value!!.progress.progressFraction)
        manager.publish(null as ActiveOperation?)
        assertNull(manager.active.value)
    }

    @Test fun resultsReachSubscriberInOrder() = runBlocking {
        val op = copy(1)
        val expected = listOf(
            OperationResult.Success(op, skipped = 2),
            OperationResult.Failed(op, FailureReason.NO_SPACE),
            OperationResult.Cancelled(op)
        )
        val received = async(start = CoroutineStart.UNDISPATCHED) { manager.results.take(3).toList() }
        expected.forEach(manager::publish)
        assertEquals(expected, received.await())
    }
}
