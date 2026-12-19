package com.meadow.tools.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameSignatureTest {
    @Test
    fun sameAndSlightlyChangedFramesAreStable() {
        val base = FrameSignature(2, 2, intArrayOf(10, 20, 30, 40))
        val same = FrameSignature(2, 2, intArrayOf(10, 20, 30, 40))
        val small = FrameSignature(2, 2, intArrayOf(12, 20, 30, 40))
        assertTrue(FrameSignatures.same(base, same))
        assertTrue(FrameSignatures.same(base, small))
    }

    @Test
    fun differentFrameIsNotStable() {
        val base = FrameSignature(2, 2, intArrayOf(10, 20, 30, 40))
        val changed = FrameSignature(2, 2, intArrayOf(200, 200, 200, 200))
        assertFalse(FrameSignatures.same(base, changed))
        assertFalse(FrameSignatures.same(base, null))
        assertFalse(FrameSignatures.same(FrameSignature(1, 1, intArrayOf(1)), base))
    }

    @Test
    fun localizedTextChangeOnMostlyWhiteExamPageIsDetected() {
        // Regression for a stalled-frame issue: a new white-background question changes only
        // a small text region, so the global mean stayed below 3 but OCR must not be skipped.
        val cols = FrameSignatures.DEFAULT_COLS
        val rows = FrameSignatures.DEFAULT_ROWS
        val base = FrameSignature(cols, rows, IntArray(cols * rows) { 245 })
        val nextQuestion = FrameSignature(cols, rows, IntArray(cols * rows) { 245 })
        var changedCells = 0
        for (row in intArrayOf(12, 13, 20, 27, 28)) {
            for (col in 8 until 48 step 2) {
                nextQuestion.luma[row * cols + col] = 170
                changedCells++
            }
        }
        assertTrue(changedCells > (cols * rows * FrameSignatures.SAME_FRAME_MAX_CHANGED_RATIO))
        assertTrue(base.meanDifference(nextQuestion) < 3f)
        assertFalse(FrameSignatures.same(base, nextQuestion, 3f))
    }

    @Test
    fun smallStatusBarOrCursorChangeStillCountsAsSame() {
        val cols = FrameSignatures.DEFAULT_COLS
        val rows = FrameSignatures.DEFAULT_ROWS
        val base = FrameSignature(cols, rows, IntArray(cols * rows) { 240 })
        val withClock = FrameSignature(cols, rows, IntArray(cols * rows) { 240 })
        for (i in 0 until 6) withClock.luma[i] = 90
        assertTrue(base.meanDifference(withClock) < 3f)
        assertTrue(FrameSignatures.same(base, withClock, 3f))
    }
}
