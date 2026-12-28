package com.vibetoon

import com.vibetoon.domain.input.StrokeStabilizer
import com.vibetoon.domain.paint.BrushExchange
import com.vibetoon.domain.paint.BrushParams
import org.junit.Assert.*
import org.junit.Test

/** 0.9.0: сглаживание штриха у самой кисти: выбор уровня, сохранение в файле кисти и безопасный дефолт для старых файлов. */
class Release090SmoothingTest {
    @Test
    fun levelFollowsBrushOrGlobal() {
        // 0 - как в настройках стилуса (поведение до 0.9.0)
        assertEquals(5, StrokeStabilizer.levelFor(0, 5))
        // 1 - выключено у этой кисти, даже если в настройках включено
        assertEquals(1, StrokeStabilizer.levelFor(1, 7))
        // свой уровень кисти важнее общего
        assertEquals(10, StrokeStabilizer.levelFor(10, 1))
        // значение вне диапазона не ломает штрих: берётся общий уровень, зажатый в 1..10
        assertEquals(3, StrokeStabilizer.levelFor(11, 3))
        assertEquals(1, StrokeStabilizer.levelFor(0, 0))
        assertEquals(10, StrokeStabilizer.levelFor(0, 99))
    }

    @Test
    fun defaultIsFollowGlobalAndNotWritten() {
        assertEquals(0, BrushParams().smoothing)
        assertEquals(StrokeStabilizer.FOLLOW_GLOBAL, BrushParams().smoothing)
        // дефолтная кисть не пишет новое поле: файлы без сглаживания не меняются
        assertFalse(BrushExchange.paramsToMap(BrushParams()).containsKey("smoothing"))
    }

    @Test
    fun roundTripKeepsSmoothing() {
        val p = BrushParams(smoothing = 7)
        val map = BrushExchange.paramsToMap(p)
        assertEquals(7, map["smoothing"])
        val back = BrushExchange.paramsFromMap(map, "t")
        assertNotNull(back)
        assertEquals(7, back!!.smoothing)
    }

    @Test
    fun oldFileWithoutFieldLoadsWithDefault() {
        val old = BrushExchange.paramsToMap(BrushParams(size = 20f)).toMutableMap().apply { remove("smoothing") }
        val back = BrushExchange.paramsFromMap(old, "old")
        assertNotNull(back)
        assertEquals(0, back!!.smoothing)
        assertEquals(20f, back.size, 0.001f)
    }

    @Test
    fun badValueIsClampedNotFatal() {
        val m = BrushExchange.paramsToMap(BrushParams()).toMutableMap().apply { put("smoothing", 42.0) }
        val back = BrushExchange.paramsFromMap(m, "x")
        assertNotNull(back)
        assertEquals(10, back!!.smoothing)
    }
}
