package com.vibetoon

import com.vibetoon.domain.anim.Effect
import com.vibetoon.domain.anim.EffectCategory
import com.vibetoon.domain.anim.EffectMath
import com.vibetoon.domain.anim.EffectRecordCache
import com.vibetoon.domain.anim.EffectTracks
import com.vibetoon.domain.anim.PrecipMath
import com.vibetoon.domain.anim.PrecipSprite
import com.vibetoon.domain.anim.PrecipStyle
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
        assertEquals(3f, EffectMath.clamp(type, 0, 7f), 0f)      // вид - не больше «Свой дождь» (0.9.2)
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
            assertTrue(cell >= PrecipMath.cellBase(m) * PrecipMath.layerCellMul(d) - 1e-4f)
        }
    }

    @Test fun cellDoesNotDependOnLengthSoLongerStreaksDoNotRunAway() {
        for (m in modes) for (d in 0 until PrecipMath.LAYERS) {
            assertEquals(PrecipMath.cell(m, 0f, d), PrecipMath.cell(m, 100f, d), 0f)
        }
    }

    @Test fun sizesFollowLengthAndSwayOnlyForSnow() {
        assertEquals(PrecipMath.RAIN_LEN_MIN * PrecipMath.cellBase(PrecipMath.MODE_RAIN), PrecipMath.size(PrecipMath.MODE_RAIN, 0f, 0), 1e-4f)
        assertEquals((PrecipMath.RAIN_LEN_MIN + PrecipMath.RAIN_LEN_SPAN) * PrecipMath.cellBase(PrecipMath.MODE_RAIN),
            PrecipMath.size(PrecipMath.MODE_RAIN, 100f, 0), 1e-3f)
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

    @Test fun wrapKeepsTimeContinuousAcrossThePeriod() {
        // время, сдвинутое на период, даёт ту же вертикаль головы (u приводится к периоду), а хэш берёт k mod период
        val period = PrecipMath.WRAP
        for (k in listOf(-5, 0, 7, 300)) {
            val u = 37.25f
            val a = PrecipMath.headRow(k, PrecipMath.wrap(u), 0.4f)
            val b = PrecipMath.headRow(k, PrecipMath.wrap(u + period), 0.4f)
            assertEquals(a, b, 1e-3f)
        }
        assertEquals(PrecipMath.hashKey(3), PrecipMath.hashKey(3 + PrecipMath.WRAP.toInt()))
        assertTrue(PrecipMath.wrap(-1f) >= 0f && PrecipMath.wrap(-1f) < period)
    }

    @Test fun modeAndDensityAreSafeForBadValues() {
        assertEquals(2, PrecipMath.mode(2.4f))
        assertEquals(0, PrecipMath.mode(-3f))
        assertEquals(0, PrecipMath.mode(Float.NaN))
        assertEquals(PrecipMath.MODE_CUSTOM, PrecipMath.mode(3.4f))   // 0.9.2: «Свой дождь» - 4-й вид
        assertEquals(PrecipMath.MODE_CUSTOM, PrecipMath.mode(9f))     // выше - зажимается в «Свой дождь»
        assertEquals(0f, PrecipMath.probability(0f, 0), 0f)
        assertTrue(PrecipMath.probability(100f, 0) > PrecipMath.probability(100f, 2))
        assertTrue(PrecipMath.PREVIEW_LAYERS < PrecipMath.LAYERS)
    }

    @Test fun customColorRoundTripsThroughExtraAndDefaultsWithoutFlag() {
        val base = EffectMath.create(type)!!
        assertEquals(PrecipStyle.DEFAULT_RGB, PrecipStyle.rgb(base))             // без флага - голубой
        assertFalse(PrecipStyle.isCustom(base))
        val c = PrecipStyle.withRgb(base, 0x102030)
        assertTrue(PrecipStyle.isCustom(c))
        assertEquals(0x102030, PrecipStyle.rgb(c))
        assertEquals(PrecipStyle.CUSTOM.toFloat(), c.p[7], 0f)
        assertEquals(PrecipStyle.DEFAULT_RGB, PrecipStyle.rgb(Effect(type, base.p)))   // без x - не падает
        assertEquals(listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), PrecipStyle.sanitize(listOf(Float.NaN, -2f)))
        assertTrue(PrecipStyle.sanitize(emptyList()).isEmpty())
        assertEquals(1f, PrecipStyle.sanitize(listOf(9f, 0f, 0f, 1f)).first(), 0f)  // каналы зажаты в 0..1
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
        assertEquals(3f, read.p[0], 0f)                  // 0.9.2: видов четыре - 7 зажимается в «Свой дождь»
        assertEquals(3f, read.p[7], 0f)                  // 4 варианта цвета: 0..3 (9 зажимается в «Свой»)
        assertTrue(read.enabled)
    }

    @Test fun customColorSurvivesProjectRoundTrip() {
        // 0.9.1: свой цвет лежит в x - раньше ContourStyle.sanitize обнулял его при загрузке
        val e = PrecipStyle.withRgb(EffectMath.create(type)!!, 0x3A8FE0)
        val meta = ProjectMeta("p", "test", 100, 100)
        val back = ProjectJson.decode(ProjectJson.encode(ProjectData(meta, fx = mapOf(7 to listOf(e)))))
            .getOrThrow().fx.getValue(7).single()
        assertTrue(PrecipStyle.isCustom(back))
        assertEquals(0x3A8FE0, PrecipStyle.rgb(back))
    }

    @Test fun projectWithoutEffectsStillOpens() {
        val meta = ProjectMeta("p", "test", 100, 100)
        assertTrue(ProjectJson.decode(ProjectJson.encode(ProjectData(meta))).getOrThrow().fx.isEmpty())
    }

    // ---- 0.9.2: «Свой дождь» (PNG-картинки) ----

    private fun custom(random: Boolean = false, spread: Float = 0f, size: Float = 25f, sprite: String? = "assets/leaf.png"): Effect =
        PrecipStyle.withCustom(PrecipStyle.withMode(EffectMath.create(type)!!, PrecipMath.MODE_CUSTOM), random = random, spread = spread, size = size).copy(sprite = sprite)

    @Test fun spriteKeyIsNonZeroAndSurvivesFloatExactly() {
        val names = listOf("assets/leaf.png", "assets/snow-1.png", "assets/sticker.png", "assets/x.png", "assets/precip-zz.png")
        for (n in names) {
            val k = PrecipSprite.key(n)
            assertTrue(k in 1..PrecipSprite.KEY_MAX)
            assertEquals(k, PrecipSprite.fromFloat(PrecipSprite.toFloat(k)))   // float точен до 2^24
        }
        assertEquals(0, PrecipSprite.fromFloat(Float.NaN))
        assertEquals(PrecipSprite.KEY_MAX, PrecipSprite.fromFloat(1e9f))
        assertTrue(PrecipSprite.id(PrecipSprite.KEY_MAX) < 1_700_000_000)   // ниже диапазона копий слоёв кадра
    }

    @Test fun customRecordCarriesSpriteKeyOnlyForCustomMode() {
        val e = custom(random = true, spread = 40f, size = 60f)
        val r = EffectMath.records(listOf(e), 0f).single()
        assertEquals(type.toFloat(), r[0], 0f)
        assertEquals(PrecipMath.MODE_CUSTOM.toFloat(), r[1], 0f)
        assertEquals(PrecipSprite.toFloat(PrecipSprite.key("assets/leaf.png")), r[14], 0f)
        assertEquals(1f, r[15], 0f)           // «Разный размер»
        assertEquals(40f, r[16], 0f)          // разброс %
        assertEquals(60f, r[17], 0f)          // размер %
        // дождь с тем же файлом - ключа картинки в записи нет: вид не «Свой дождь»
        val rain = EffectMath.records(listOf(e.copy(p = e.p.toMutableList().also { it[0] = 0f })), 0f).single()
        assertEquals(0f, rain[14], 0f)
    }

    @Test fun changingColorKeepsSizingFields() {
        val e = custom(random = true, spread = 40f, size = 60f)
        val c = PrecipStyle.withRgb(e, 0x123456)
        assertEquals(0x123456, PrecipStyle.rgb(c))
        assertTrue(PrecipStyle.randomSize(c))
        assertEquals(40f, PrecipStyle.spreadPct(c), 0f)
        assertEquals(60f, PrecipStyle.sizePct(c), 0f)
        assertEquals("assets/leaf.png", c.sprite)
    }

    @Test fun modeSwitchToCustomGivesDefaultSizeOnce() {
        val c = PrecipStyle.withMode(EffectMath.create(type)!!, PrecipMath.MODE_CUSTOM)
        assertEquals(PrecipMath.CUSTOM_SIZE_DEFAULT, PrecipStyle.sizePct(c), 0f)
        assertEquals(PrecipMath.MODE_CUSTOM, PrecipStyle.mode(c))
        assertEquals(PrecipMath.MODE_RAIN, PrecipStyle.mode(PrecipStyle.withMode(c, PrecipMath.MODE_RAIN)))
        assertEquals(7f, PrecipStyle.sizePct(PrecipStyle.withCustom(c, size = 7f)), 0f)
    }

    @Test fun sanitizeKeepsCustomFieldsInTheirRanges() {
        val out = PrecipStyle.sanitize(listOf(0.5f, 0f, 0f, 1f, 0.9f, 0.7f, 150f, 250f))
        assertEquals(0f, out[4], 0f)          // x4 не используется
        assertEquals(1f, out[5], 0f)          // «Разный размер» - 0/1
        assertEquals(PrecipMath.CUSTOM_SPREAD_MAX, out[6], 0f)
        assertEquals(100f, out[7], 0f)
        assertEquals(0.5f, out[0], 0f)        // цвет - 0..1 без изменений
    }

    @Test fun spreadStaysInRangeAndIsDeterministicPerParticle() {
        assertEquals(1f, PrecipMath.spreadMul(false, 80f, 0.9f), 0f)
        assertEquals(0.5f, PrecipMath.spreadMul(true, 50f, 0f), 1e-6f)
        assertEquals(1.5f, PrecipMath.spreadMul(true, 50f, 1f), 1e-6f)
        assertEquals(0.1f, PrecipMath.spreadMul(true, 999f, 0f), 1e-6f)    // разброс зажат в 90 %
        assertEquals(PrecipMath.spreadMul(true, 30f, 0.37f), PrecipMath.spreadMul(true, 30f, 0.37f), 0f)
    }

    @Test fun customPictureNeverExceedsItsCellAndSharesRainGrid() {
        for (d in 0 until PrecipMath.LAYERS) {
            val cap = PrecipMath.CUSTOM_HALF_CAP * PrecipMath.cell(PrecipMath.MODE_CUSTOM, 0f, d)
            assertTrue(PrecipMath.customHalf(100f, d, 2f) <= cap + 1e-4f)
            assertEquals(PrecipMath.cell(PrecipMath.MODE_RAIN, 0f, d), PrecipMath.cell(PrecipMath.MODE_CUSTOM, 0f, d), 0f)
            assertEquals(PrecipMath.velocity(PrecipMath.MODE_RAIN, 57f, d), PrecipMath.velocity(PrecipMath.MODE_CUSTOM, 57f, d), 0f)
        }
        // размер меняет картинку, но не сетку
        assertTrue(PrecipMath.customHalf(80f, 0) > PrecipMath.customHalf(20f, 0))
    }

    @Test fun presetsKeepTheirOwnShapesAndNoSpriteKey() {
        // Дождь, Снег и Град с картинкой в проекте - ключа в записи нет, форма и шаг - как раньше
        val rain = EffectMath.records(listOf(custom().copy(p = custom().p.toMutableList().also { it[0] = 2f })), 0f).single()
        assertEquals(0f, rain[14], 0f)
        assertEquals(PrecipMath.cellBase(PrecipMath.MODE_HAIL), PrecipMath.cell(PrecipMath.MODE_HAIL, 0f, 0), 0f)
    }
}
