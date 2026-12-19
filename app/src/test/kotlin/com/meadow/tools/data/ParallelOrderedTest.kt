package com.meadow.tools.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class ParallelOrderedTest {
    @Test
    fun runsWithBoundedConcurrencyAndKeepsOrder() = runBlocking {
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val progress = Collections.synchronizedList(ArrayList<Int>())
        val results = parallelOrdered(
            total = 8,
            concurrency = 3,
            onProgress = { done, _ -> progress.add(done) }
        ) { index ->
            val now = active.incrementAndGet()
            maxActive.updateAndGet { maxOf(it, now) }
            delay(80)
            active.decrementAndGet()
            "item$index"
        }
        assertEquals((0 until 8).map { "item$it" }, results)
        assertEquals(3, maxActive.get())
        assertEquals((1..8).toList(), progress.sorted())
    }

    @Test
    fun singleItemAndZeroConcurrencyClampToOne() = runBlocking {
        val results = parallelOrdered(total = 2, concurrency = 0) { "x$it" }
        assertEquals(listOf("x0", "x1"), results)
        assertEquals(emptyList<String>(), parallelOrdered(total = 0, concurrency = 4) { "never" })
    }

    @Test
    fun taskFailureIsRethrown() = runBlocking {
        try {
            parallelOrdered(total = 4, concurrency = 2) { index ->
                if (index == 1) throw IllegalStateException("boom")
                delay(50)
                index
            }
            fail("expected failure")
        } catch (e: IllegalStateException) {
            assertEquals("boom", e.message)
        }
        assertTrue(true)
    }
}
