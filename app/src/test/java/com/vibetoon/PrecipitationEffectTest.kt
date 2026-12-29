package com.vibetoon

import com.vibetoon.domain.anim.Effect
import com.vibetoon.domain.anim.EffectCategory
import com.vibetoon.domain.anim.EffectMath
import com.vibetoon.domain.anim.EffectRecordCache
import com.vibetoon.domain.anim.EffectTracks
import com.vibetoon.domain.anim.PrecipMath
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.project.ProjectJson
import com.vibetoon.domain.project.ProjectMeta
import com.vibetoon.domain.render.FxBudget
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.9.0: осадки (Дождь / Снег / Град): модель и шейдерная запись, детерминизм по времени, сетка ячеек (частица не
 * выходит за ячейку), фаза падения, бюджет превью, сохранение в .tsproj с безопасными значениями.
 */
class PrecipitationEffectTest {
    private val type = EffectMath.PRECIPITATION
    private val modes = listOf(PrecipMath.MODE_RAIN, PrecipMath.MODE_SNOW, PrecipMath.MODE_HAIL)

    @Test fun registeredWithUniqueTypeCategoryHintAndTimeRecord() {
        val types = EffectMath.DEFS.map { it.type }
        assertEquals(types.size, types.toSet().size)
        assertEquals(34, type)
        val d = EffectMath.def(type)
        assertNotNull(d)
        assertEquals(EffectCategory.WEATHER, d!!.category)
        assertTrue(d.params.size <= EffectTracks.PARAMS)
        assertTrue(d.hint.isNotEmpty())
        assertEquals(-1, d.colorAt)                       // цвет - вариант списка, не пипетка
        assertFalse(EffectMath.isTransform(type))
        assertTrue(EffectMath.usesTime(type))
        assertEquals(EffectMath.PRECIP_MODES, d.params[0].options)
        assertEquals(EffectMath.PRECIP_COLORS, d.params[7].options)
    }

    @Test fun defaultsAreTheRainPresetAndSurviveClamping() {
        val e = EffectMath.create(type)!!
        assertEquals(PrecipMath.MODE_RAIN.toFloat(), e.p[0], 0f)
        assertEquals(57f, e.p[1], 0f)                     // «Скорость» как на скриншоте
        assertEquals(1f, e.p[7], 0f)
        assertEquals(2f, EffectMath.clamp(type, 0, 7f), 0f)      // вид - не больше «Града»
        assertEquals(0f, EffectMath.clamp(type, 0, -3f), 0f)
        assertEquals(0f, EffectMath.clamp(type, 0, Float.NaN), 0f)
    }

    @Test fun shaderRecordCarriesTimeAndSameTimeGivesSameRecord() {
        val e = EffectMath.create(type)!!
        val a = EffectMath.records(listOf(e), 2.5f)
        assertEquals(1, a.size)
        assertEquals(type.toFloat(), a[0][0], 0f)
        assertEquals(2.5f, a[0][9], 0f)                   // время - для фазы частиц
        assertArrayEquals(a[0], EffectMath.records(listOf(e), 2.5f)[0], 0f)   // пауза, протяжка, экспорт - тот же кадр
        assertTrue(EffectMath.records(listOf(e), 2.6f)[0][9] != a[0][9])
    }

    @Test fun cacheAndBudgetFollowTime() {
        val e = EffectMath.create(type)!!
        assertFalse(EffectRecordCache.isStatic(listOf(e)))            // запись зависит от времени - кэш не держим
        assertTrue(type in FxBudget.HEAVY_TYPES)                      // в превью бюджет снижает качество
        assertFalse(type in FxBudget.HEAVY_OFF_TYPES)                 // во время Play не выключается целиком
    }

    @Test fun particleNeverLeavesItsCellSoThreeByThreeNeighboursAreEnough() {
        for (m in modes) for (len in listOf(0f, 10f, 25f, 60f, 100f)) for (d in 0 until PrecipMath.LAYERS) {
            val cell = PrecipMath.cell(m, len, d)
            assertTrue("mode $m len $len layer $d", PrecipMath.extent(m, len, d) <= cell + 1e-4f)
            assertTrue(cell >= PrecipMath.BASE_CELL * PrecipMath.layerCellMul(d) - 1e-4f)
        }
    }

    @Test fun sizesFollowLengthAndSwayOnlyForSnow() {
        assertEquals(6f, PrecipMath.size(PrecipMath.MODE_RAIN, 0f, 0), 1e-4f)
        assertEquals(180f, PrecipMath.size(PrecipMath.MODE_RAIN, 100f, 0), 1e-4f)
        assertTrue(PrecipMath.size(PrecipMath.MODE_SNOW, 100f, 0) > PrecipMath.size(PrecipMath.MODE_SNOW, 0f, 0))
        assertTrue(PrecipMath.sway(PrecipMath.MODE_SNOW, 0) > 0f)
        assertEquals(0f, PrecipMath.sway(PrecipMath.MODE_HAIL, 0), 0f)
        assertEquals(0f, PrecipMath.sway(PrecipMath.MODE_RAIN, 0), 0f)
        // ближние частицы крупнее и быстрее дальних
        assertTrue(PrecipMath.size(PrecipMath.MODE_RAIN, 50f, 0) > PrecipMath.size(PrecipMath.MODE_RAIN, 50f, 2))
        assertTrue(PrecipMath.layerSpeed(0) > PrecipMath.layerSpeed(2))
    }

    @Test fun speedPresetsOrderSnowRainHailAndZeroIsStill() {
        assertTrue(PrecipMath.maxSpeed(PrecipMath.MODE_SNOW) < PrecipMath.maxSpeed(PrecipMath.MODE_RAIN))
        assertTrue(PrecipMath.maxSpeed(PrecipMath.MODE_RAIN) < PrecipMath.maxSpeed(PrecipMath.MODE_HAIL))
        assertEquals(1500f, PrecipMath.velocity(PrecipMath.MODE_RAIN, 100f, 0), 1e-3f)
        assertEquals(0f, PrecipMath.velocity(PrecipMath.MODE_RAIN, 0f, 0), 0f)
        assertEquals(0f, PrecipMath.velocity(PrecipMath.MODE_HAIL, Float.NaN, 0), 0f)
    }

    @Test fun phaseIsPeriodicInTimeAndConstantWithoutSpeed() {
        val cell = PrecipMath.cell(PrecipMath.MODE_RAIN, 25f, 0)
        val v = PrecipMath.velocity(PrecipMath.MODE_RAIN, 57f, 0)
        val h = 0.3f
        val p0 = PrecipMath.phase(h, 1f, v, cell)
        assertTrue(p0 >= 0f && p0 < 1f)
        assertEquals(p0, PrecipMath.phase(h, 1f + cell / v, v, cell), 1e-3f)     // один период - тот же кадр
        assertEquals(h, PrecipMath.phase(h, 7f, 0f, cell), 1e-6f)                // скорость 0 - статичный снег
    }

    @Test fun fadeHidesTheWrapAtCellEdges() {
        assertEquals(1f, PrecipMath.fade(0.5f), 1e-6f)
        assertEquals(0f, PrecipMath.fade(0f), 1e-6f)
        assertTrue(PrecipMath.fade(0.97f) < 0.5f)
    }

    @Test fun modeAndDensityAreSafeForBadValues() {
        assertEquals(2, PrecipMath.mode(2.4f))
        assertEquals(0, PrecipMath.mode(-3f))
        assertEquals(0, PrecipMath.mode(Float.NaN))
        assertEquals(0f, PrecipMath.probability(0f, 0), 0f)
        assertTrue(PrecipMath.probability(100f, 0) > PrecipMath.probability(100f, 2))
        assertTrue(PrecipMath.PREVIEW_LAYERS < PrecipMath.LAYERS)
    }

    @Test fun savesAndLoadsInProjectAndClampsBadModeOnRead() {
        val e = Effect(type, listOf(2f, 80f, 40f, 30f, -20f, 70f, 123f, 2f))
        val meta = ProjectMeta("p", "test", 100, 100)
        val back = ProjectJson.decode(ProjectJson.encode(ProjectData(meta, fx = mapOf(7 to listOf(e)))))
            .getOrThrow().fx.getValue(7).single()
        assertEquals(type, back.type)
        assertEquals(e.p, back.p)
        assertTrue(back.enabled)

        // файл с выходящим за пределы видом и без поля «on» - открывается, вид зажат, эффект включён
        val raw = "{\"version\":8,\"id\":\"p\",\"fx\":{\"7\":[{\"t\":34,\"p\":[7,57,60,25,10,80,0,9]}]}}"
        val read = ProjectJson.decode(raw).getOrThrow().fx.getValue(7).single()
        assertEquals(2f, read.p[0], 0f)
        assertEquals(2f, read.p[7], 0f)
        assertTrue(read.enabled)
    }

    @Test fun projectWithoutEffectsStillOpens() {
        val meta = ProjectMeta("p", "test", 100, 100)
        assertTrue(ProjectJson.decode(ProjectJson.encode(ProjectData(meta))).getOrThrow().fx.isEmpty())
    }
}
