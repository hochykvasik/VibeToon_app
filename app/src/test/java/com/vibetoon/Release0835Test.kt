package com.vibetoon

import com.vibetoon.domain.anim.ExportMath
import com.vibetoon.domain.anim.PadColors
import com.vibetoon.domain.anim.PadKeyEdit
import com.vibetoon.domain.anim.PadKeyRef
import com.vibetoon.domain.anim.PadPreset
import com.vibetoon.domain.anim.PhysCore
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PhysSeg
import com.vibetoon.domain.anim.SceneMath
import com.vibetoon.domain.anim.SceneRange
import com.vibetoon.domain.export.ExportCompleteness
import com.vibetoon.domain.input.PenClock
import com.vibetoon.domain.input.PenLatency
import com.vibetoon.domain.paint.BrushExtras
import com.vibetoon.domain.paint.BrushParams
import com.vibetoon.domain.paint.DabStroker
import com.vibetoon.domain.ui.BatterySlider
import com.vibetoon.domain.ui.BrushMenuSpec
import com.vibetoon.domain.ui.Glass
import com.vibetoon.domain.ui.LocaleContextKey
import com.vibetoon.domain.ui.QuickReset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.8.35: контраст стекла и «Настроек», поворот без пересборки контекста, «Все ключи контроллера» с одного ключа,
 * кнопка сброса вместо лишнего крестика, предел толчка физики, полнота кадров MOV/GIF/PNG, число кадров экспорта
 * (414 кадров, смена fps и отрезка), заливка «батареек» акцентом темы, окно кистей без растяжения превью, штампы
 * штриха без копии, диагностика задержки пера, список проектов без повторного обхода.
 */
class Release0835Test {
    private fun src(path: String) = File("src/main/java/com/vibetoon/$path").readText()
    private fun member(s: String, start: String): String {
        val i = s.indexOf(start); assertTrue(start, i >= 0)
        val t = s.substring(i)
        return t.substring(0, t.indexOf("\n    }\n").let { if (it < 0) t.length else it })
    }
    private val vm by lazy { src("ui/MainViewModel.kt") }

    // ---------------------------------------------------------------- 3. стекло и читаемость «Настроек»

    /** Цвета схемы приложения (AppTheme.schemeFor) - приближение смешения в sRGB (поверхности почти нейтральные). */
    private val accents = intArrayOf(0xFF4558E8.toInt(), 0xFFE84747.toInt(), 0xFF2FBF62.toInt(), 0xFFAA4BE8.toInt(),
        0xFFEB9438.toInt(), 0xFFE848C8.toInt(), 0xFF3FA6EA.toInt(), 0xFF70757D.toInt())
    private fun mix(a: Int, b: Int, t: Float) = Glass.composite(b, t, a)
    private fun surface(accent: Int, dark: Boolean) = if (dark) mix(0xFF17171A.toInt(), accent, 0.04f) else mix(0xFFFFFFFF.toInt(), accent, 0.03f)
    private fun onSurface(dark: Boolean) = if (dark) 0xFFE6E6EA.toInt() else 0xFF1B1B1F.toInt()
    private fun onSurfaceVariant(dark: Boolean) = if (dark) 0xFFC6C6D0.toInt() else 0xFF45464F.toInt()
    private fun primary(accent: Int, dark: Boolean) = if (dark) mix(accent, 0xFFFFFFFF.toInt(), 0.3f) else accent

    @Test
    fun glassTextKeepsContrastOnAnyBackdropInEveryTheme() {
        val glass = Glass.spec(true, 33, true)
        assertEquals(Glass.GLASS_ALPHA, glass.fillAlpha, 0f)
        assertTrue("стекло плотнее, чем в 0.8.33 (0.82)", Glass.GLASS_ALPHA >= 0.9f)
        assertTrue("затемнение за стеклом сильнее, чем в 0.8.33 (0.18)", Glass.GLASS_DIM > 0.18f && Glass.GLASS_DIM < Glass.SOLID_DIM)
        for (dark in listOf(false, true)) for (a in accents) {
            val fill = surface(a, dark)
            val main = Glass.worstContrast(onSurface(dark), fill, glass.fillAlpha)
            assertTrue("текст onSurface на стекле (dark=$dark, ${Integer.toHexString(a)}): $main", main >= Glass.MIN_TEXT_CONTRAST)
            val hint = Glass.worstContrast(onSurfaceVariant(dark), fill, glass.fillAlpha)
            assertTrue("подпись onSurfaceVariant: $hint", hint >= Glass.MIN_HINT_CONTRAST)
            // без стекла (сплошное окно) - тем более
            assertTrue(Glass.worstContrast(onSurface(dark), fill, 1f) >= Glass.MIN_TEXT_CONTRAST)
        }
    }

    @Test
    fun blackFallbackTextWasTheBugOnDarkGlass() {
        // причина из скриншотов «Общие» и «Внешний вид»: Text без цвета брал LocalContentColor по умолчанию - чёрный
        val dark = surface(accents[0], true)
        val black = Glass.worstContrast(0xFF000000.toInt(), dark, Glass.GLASS_ALPHA)
        assertTrue("чёрный на тёмном стекле нечитаем: $black", black < Glass.MIN_HINT_CONTRAST)
        val dialog = src("ui/shell/AdaptiveDialog.kt")
        assertTrue(dialog.contains("StudioDialogSurface("))
        assertTrue(src("ui/shell/StudioDialogSurface.kt").contains("contentColor = MaterialTheme.colorScheme.onSurface"))
        assertTrue(src("ui/theme/AppTheme.kt").contains("androidx.compose.material3.LocalContentColor provides scheme.onBackground"))
        // одно стекло у всех окон-диалогов (AlertDialog приложения - «Библиотека ассетов», окно цвета и другие)
        val alert = src("ui/motion/AlertDialog.kt")
        assertTrue(alert.contains("GlassWindowSetup(glass)"))
        assertTrue(alert.contains("confirmButton()"))
        assertTrue(alert.contains("containerColor.copy(alpha = maxOf(0.97f, glass.fillAlpha))"))
    }

    @Test
    fun windowBlurNeverReachesRenderOrExport() {
        // размытие окна - только всплывающие окна интерфейса; рендер и экспорт (MP4/MOV/GIF/PNG) о стекле не знают
        val roots = listOf(File("src/main/java/com/vibetoon/render"), File("src/main/java/com/vibetoon/domain/export"), File("src/main/cpp"))
        for (root in roots) root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "cpp" || it.extension == "h") }.forEach { f ->
            val t = f.readText()
            assertFalse(f.path, t.contains("domain.ui.Glass") || t.contains("Glass.spec") || t.contains("blurBehindRadius") || t.contains("FLAG_BLUR_BEHIND"))
        }
        for (fn in listOf("fun exportGif(", "fun exportPngZip(", "fun exportMov(")) assertFalse(fn, member(vm, fn).contains("Glass"))
    }

    // ---------------------------------------------------------------- 5. поворот без пересборки контекста языка

    @Test
    fun rotationKeepsLocaleContextKey() {
        val portrait = LocaleContextKey.of("ru", "ru-RU", 0x21, 1f, 480)
        // поворот: та же конфигурация ресурсов (ориентация и размеры в ключ не входят)
        assertEquals(portrait, LocaleContextKey.of("ru", "ru-RU", 0x21, 1f, 480))
        // ночной режим, язык, шрифт, плотность - новый контекст
        assertNotEquals(portrait, LocaleContextKey.of("ru", "ru-RU", 0x11, 1f, 480))
        assertNotEquals(portrait, LocaleContextKey.of("en", "ru-RU", 0x21, 1f, 480))
        assertNotEquals(portrait, LocaleContextKey.of("ru", "ru-RU", 0x21, 1.15f, 480))
        assertNotEquals(portrait, LocaleContextKey.of("ru", "ru-RU", 0x21, 1f, 560))
        assertNotEquals(portrait, LocaleContextKey.of("ru", "en-US", 0x21, 1f, 480))
        // тип устройства в uiMode (не ночь) ключ не меняет
        assertEquals(portrait, LocaleContextKey.of("ru", "ru-RU", 0x23, 1f, 480))
        val act = src("MainActivity.kt")
        assertTrue(act.contains("val locCtx = remember(locKey)"))
        assertFalse("контекст языка больше не по всей конфигурации", act.contains("remember(settings.effectiveLang, sysConfig)"))
        assertTrue(act.contains("android.content.res.Configuration(sysConfig).apply { setLocales(locCtx.resources.configuration.locales) }"))
    }

    // ---------------------------------------------------------------- 5. 2D-контроллеры: «Все ключи контроллера» с одного ключа

    private fun eye(id: Int) = PadPreset.EYEBALL.create(id, "Глаз", listOf(10)).copy(color = PadColors.forPreset(PadPreset.EYEBALL))

    @Test
    fun allKeysOfSelectedControllerFromOneKey() {
        var a = eye(1); a = a.copy(x = a.x.withKey(0, 0f).withKey(8, 1f).withKey(20, 0.5f))
        val b = eye(2)   // активный контроллер без ключей
        val pads = listOf(a, b)
        val one = setOf(PadKeyRef(1, 0, 8))
        // долгое нажатие на ключ контроллера 1 при активном 2: раньше - ключи активного (пусто), строка 2D пропадала
        assertTrue(PadKeyEdit.prune(pads, PadKeyEdit.allOf(b)).isEmpty())
        val all = PadKeyEdit.allOfSelection(pads, one, active = 2)
        assertEquals(setOf(PadKeyRef(1, 0, 0), PadKeyRef(1, 0, 8), PadKeyRef(1, 0, 20)), all)
        assertTrue("с одного ключа выделение не пустеет", all.containsAll(one))
        // нет выделения - активный контроллер
        assertEquals(PadKeyEdit.allOf(a), PadKeyEdit.allOfSelection(pads, emptySet(), active = 1))
        // несколько контроллеров в выделении - ключи всех
        var c = eye(3); c = c.copy(x = c.x.withKey(4, 0.2f))
        assertEquals(4, PadKeyEdit.allOfSelection(listOf(a, b, c), setOf(PadKeyRef(1, 0, 0), PadKeyRef(3, 0, 4)), 2).size)
        val tl = src("ui/timeline/TimelinePanel.kt")
        assertTrue(tl.contains("OutlinedButton(onClick = vm::padSelectAllOfSelection,"))
        assertTrue(tl.contains("if (rowNow.value.pad >= 0) vm.padSelect(rowNow.value.pad)"))
    }

    // ---------------------------------------------------------------- 5. лишний плавающий крестик

    @Test
    fun resetButtonOnlyWhenThereIsSomethingToReset() {
        assertFalse(QuickReset.layerChanged(0f, 0f, 100f, 100f, 0f, 100f))
        assertTrue(QuickReset.layerChanged(3f, 0f, 100f, 100f, 0f, 100f))
        assertTrue(QuickReset.layerChanged(0f, 0f, 100f, 100f, 15f, 100f))
        assertTrue(QuickReset.layerChanged(0f, 0f, 100f, 100f, 0f, 50f))
        assertTrue(QuickReset.layerChanged(Float.NaN, 0f, 100f, 100f, 0f, 100f))
        // выделенный слой без правок - кнопки нет (раньше висел «крестик»)
        assertEquals(QuickReset.Target.NONE, QuickReset.target(false, true, true, false, false, false))
        assertEquals(QuickReset.Target.LAYER, QuickReset.target(false, true, true, true, false, false))
        assertEquals(QuickReset.Target.SELECTION_BOX, QuickReset.target(true, false, true, false, false, false))
        assertEquals(QuickReset.Target.NONE, QuickReset.target(false, true, true, true, true, false))
        val shell = src("ui/shell/EditorShell.kt")
        val btn = member(shell, "private fun QuickResetButton(")
        assertTrue(btn.contains("Icons.Default.Refresh"))
        assertFalse("значок - не крестик", btn.contains("Icons.Default.Close"))
        assertTrue(btn.contains("QuickReset.target(boxOpen, boxIdentity, selected != null, changed, playing, full)"))
    }

    // ---------------------------------------------------------------- 5. физика: предел толчка на резком развороте

    /** Одно звено, отклик 1 (без запаздывания): ход корня [root] за [sec] с при 60 Гц; наибольшее |отставание| после [after] с. */
    private fun maxLag(root: (Float) -> Float, sec: Float, after: Float = 0f, capped: Boolean = true): Float {
        val seg = PhysSeg()
        val cf = FloatArray(PhysMath.COEF * PhysMath.MAX_SEGS); PhysCore.coef(listOf(seg), cf, 0)
        val st = FloatArray(PhysMath.GROUP_STRIDE)
        PhysCore.reset(st, 0, 1, root(0f), 0f)
        val dt = PhysMath.DT
        var t = 0f; var mx = 0f
        // эталон без предела (формула до 0.8.35) - для проверки, что плавное движение не изменилось
        var px = root(0f); var sp = 0f; var x = 0f; var v = 0f
        val w = cf[0]; val z = cf[1]; val g = cf[2]
        while (t < sec) {
            t += dt
            val r = root(t)
            val lag = if (capped) {
                PhysCore.step(st, 0, cf, 0, 1, r, 0f, dt)
                PhysCore.lag(st, 0, 0, 0, r, 0f)
            } else {
                val pv = (r - px) / dt
                val ka = 1f - kotlin.math.exp(-dt / PhysMath.KICK_T)
                val spn = sp + ka * (pv - sp)
                v -= g * (spn - sp); sp = spn
                v += (-w * w * x - 2f * z * w * v) * dt; x += v * dt
                px = r; x
            }
            if (t >= after) mx = maxOf(mx, kotlin.math.abs(lag))
        }
        return mx
    }

    @Test
    fun sharpReversalKickIsLimitedSmoothMotionUnchanged() {
        val reversal = { t: Float -> if (t < 0.25f) -1f + 8f * t else if (t < 0.5f) 1f - 8f * (t - 0.25f) else -1f }
        val free = maxLag(reversal, 4f, capped = false)
        val limited = maxLag(reversal, 4f)
        assertTrue("разворот без предела раскачивал сильнее: $free vs $limited", limited < free * 0.85f)
        assertTrue("качание не пропало: $limited", limited > 0.2f)
        // плавное движение и линейные ключи за 1 с - как раньше
        val gentle = { t: Float -> if (t < 1f) -1f + 2f * (0.5f - 0.5f * kotlin.math.cos(Math.PI.toFloat() * t)) else 1f }
        assertEquals(maxLag(gentle, 4f, capped = false), maxLag(gentle, 4f), 1e-4f)
        val keys = { t: Float -> if (t < 1f) -1f + 2f * t else 1f }
        assertEquals(maxLag(keys, 4f, capped = false), maxLag(keys, 4f), 1e-4f)
        assertEquals(120f, PhysMath.KICK_MAX_ACC, 0f)
    }

    // ---------------------------------------------------------------- 4. экспорт: число кадров, отрезок, fps

    @Test
    fun exportFrameMappingKeepsEveryFrameFor414Frames() {
        val dur = 414; val fps = 30
        for (out in listOf(12, 24, 25, 30, 50, 60, 120)) {
            val n = ExportMath.frameCount(dur, fps, out)
            assertEquals(Math.round(dur * out / fps.toDouble()).toInt(), n)
            var prev = -1
            val seen = HashSet<Int>()
            for (i in 0 until n) {
                val pf = ExportMath.projectFrame(i, fps, out, dur)
                assertTrue("кадр $pf в пределах проекта", pf in 0 until dur)
                assertTrue("время не идёт назад", pf >= prev); prev = pf
                seen += pf
            }
            assertEquals("первый кадр - начало", 0, ExportMath.projectFrame(0, fps, out, dur))
            // последний кадр видео - не раньше, чем за один кадр видео до конца проекта
            assertTrue(prev >= dur - 1 - kotlin.math.ceil(fps / out.toDouble()).toInt())
            if (out >= fps) assertEquals("при fps видео ≥ fps проекта ни один кадр не теряется ($out)", dur, seen.size)
        }
        // отрезок (сцена) обрезан и продлён - кадры только внутри отрезка, с его начала
        for (range in listOf(SceneRange(1, "a", 100, 300), SceneRange(2, "b", 0, 414), SceneRange(3, "c", 380, 414))) for (out in listOf(24, 30, 60)) {
            val n = ExportMath.frameCount(range.length, fps, out)
            assertEquals(range.start, SceneMath.exportFrame(0, fps, out, range))
            for (i in 0 until n) assertTrue(SceneMath.exportFrame(i, fps, out, range) in range.start until range.end)
            if (out >= fps) assertEquals(range.length, (0 until n).map { SceneMath.exportFrame(it, fps, out, range) }.toSet().size)
        }
    }

    @Test
    fun movGifPngCheckFrameCompletenessLikeMp4() {
        assertEquals(listOf("MP4", "MOV", "GIF", "PNG"), ExportCompleteness.CHECKED_FORMATS)
        for (fn in listOf("fun exportGif(", "fun exportPngZip(", "fun exportMov(")) {
            val b = member(vm, fn)
            assertTrue(fn, b.contains("val completeness = com.vibetoon.domain.export.ExportCompleteness()"))
            assertTrue(fn, b.contains("captureExportFrame(scene, transparent, w, h, cancel, i, completeness)"))
            assertTrue(fn, b.contains("completeness.note()"))
        }
        val cap = member(vm, "                                           index: Int, completeness: com.vibetoon.domain.export.ExportCompleteness?): ByteArray? {")
        assertTrue(cap.contains("completeness.onFrame(index, missing, SystemClock.uptimeMillis())"))
        assertTrue(cap.contains("onExportFrameMissing(missing)"))
        assertTrue(src("render/VtGLSurfaceView.kt").contains("lastCaptureMissing = com.vibetoon.domain.export.ExportCompleteness.missingOf(RenderNative.frameStats(handle))"))
        // повтор снимка с тем же правилом ожидания, что у MP4: не дождались - кадр записан и попал в итог
        val c = ExportCompleteness(frameWaitMs = 100, totalWaitMs = 1000)
        assertEquals(ExportCompleteness.Decision.RETRY, c.onFrame(5, 2, 0))
        assertEquals(ExportCompleteness.Decision.ACCEPT_INCOMPLETE, c.onFrame(5, 2, 150))
        assertEquals(ExportCompleteness.Decision.ACCEPT, c.onFrame(6, 0, 160))
        assertTrue(c.note()!!.contains("6"))
        assertNull(ExportCompleteness().note())
    }

    // ---------------------------------------------------------------- 6. «батарейки» - цвет акцента темы

    @Test
    fun batteryFillFollowsThemeAccentAndKeepsLabelReadable() {
        for (dark in listOf(false, true)) for (a in accents) {
            val p = primary(a, dark)
            val track = if (dark) 0xFF2A2A2F.toInt() else 0xFFF0F0F5.toInt()
            // заливка «Рисования без панелей» - смесь акцента и дорожки: при полной шкале ближе к акценту, чем к дорожке
            val full = BatterySlider.accentFill(p, track, 1f)
            assertTrue(dist(full, p) < dist(full, track))
            // подпись - лучшая из тёмной (#111) и белой: для средних по яркости акцентов предел достижимого ~4.35:1
            for (t in listOf(0f, 0.5f, 1f)) {
                val f = BatterySlider.accentFill(p, track, t)
                assertTrue("подпись на заливке контрастна", Glass.contrast(BatterySlider.textOn(f), f) >= 4.3f)
            }
            // поле строки кисти: подпись onSurface поверх акцента
            val bg = surface(a, dark)
            val under = Glass.composite(p, BatterySlider.accentAlpha(1f), bg)
            assertTrue("onSurface на заливке поля (dark=$dark ${Integer.toHexString(a)})", Glass.contrast(onSurface(dark), under) >= Glass.MIN_TEXT_CONTRAST)
        }
        assertTrue(src("ui/inspector/ScrubField.kt").contains("accent.copy(alpha = com.vibetoon.domain.ui.BatterySlider.accentAlpha(t))"))
        assertFalse(src("ui/inspector/ScrubField.kt").contains("BatterySlider.fillArgb(battery, t)"))
        assertTrue(src("ui/shell/BatteryBar.kt").contains("BatterySlider.accentFill(MaterialTheme.colorScheme.primary.toArgb(), track.toArgb(), t)"))
    }

    private fun dist(a: Int, b: Int): Int {
        fun c(x: Int, s: Int) = (x shr s) and 0xFF
        return kotlin.math.abs(c(a, 16) - c(b, 16)) + kotlin.math.abs(c(a, 8) - c(b, 8)) + kotlin.math.abs(c(a, 0) - c(b, 0))
    }

    // ---------------------------------------------------------------- 6. окно кистей: превью без растяжения

    @Test
    fun brushCardPreviewIsNotStretched() {
        // было: окно 440 dp, колонка разделов 118, карточка ~297×40 dp, картинка 256×64 растягивалась почти вдвое
        assertTrue(BrushMenuSpec.stretch(297f, 40f) > 1.8f)
        assertEquals(1f, BrushMenuSpec.stretch(240f, 240f / BrushMenuSpec.PREVIEW_ASPECT), 1e-4f)
        assertEquals(360, BrushMenuSpec.panelWidth(2560))
        assertEquals(304, BrushMenuSpec.panelWidth(320))
        assertEquals(280, BrushMenuSpec.panelWidth(200))
        assertEquals(4f, BrushMenuSpec.PREVIEW_ASPECT, 0f)
        val shell = src("ui/shell/EditorShell.kt")
        assertTrue(shell.contains("Modifier.fillMaxWidth().aspectRatio(com.vibetoon.domain.ui.BrushMenuSpec.PREVIEW_ASPECT)"))
        assertTrue(shell.contains("contentScale = androidx.compose.ui.layout.ContentScale.Fit)"))
        assertTrue(vm.contains("val w = com.vibetoon.domain.ui.BrushMenuSpec.PREVIEW_W_PX; val h = com.vibetoon.domain.ui.BrushMenuSpec.PREVIEW_H_PX"))
    }

    // ---------------------------------------------------------------- 5. штрих: штампы без копии, задержка пера

    private fun collect(p: BrushParams, into: Boolean): FloatArray {
        val s = DabStroker(p)
        val out = ArrayList<Float>()
        fun put(b: FloatArray, n: Int) { for (k in 0 until n * DabStroker.STRIDE) out += b[k] }
        for (i in 0..60) {
            val x = 10f + i * 7.5f; val y = 50f + 30f * kotlin.math.sin(i * 0.2f); val pr = 0.3f + 0.6f * (i % 10) / 10f
            if (into) s.addInto(x, y, pr, i * 4L, DabStroker.DabSink { b, n -> put(b, n) })
            else s.add(x, y, pr, i * 4L).let { put(it, it.size / DabStroker.STRIDE) }
        }
        s.end().let { put(it, it.size / DabStroker.STRIDE) }
        return out.toFloatArray()
    }

    @Test
    fun addIntoGivesTheSameDabsAsAdd() {
        val base = BrushParams()
        for (p in listOf(base, base.copy(ext = BrushExtras(endThickness = 0f, endLengthPx = 80f)), base.copy(ext = BrushExtras(startThickness = 0.2f, startLengthPx = 60f)))) {
            val a = collect(p, into = false); val b = collect(p, into = true)
            assertTrue(a.isNotEmpty())
            assertArrayEquals(a, b, 0f)
        }
        val core = member(vm, "    private fun paintMoveCore(sx: Float, sy: Float, pressure: Float) {")
        assertTrue(core.contains("st.addInto(p.first * strokeSize[0], p.second * strokeSize[1], pressure, penClock.next(SystemClock.uptimeMillis()), dabSink)"))
    }

    @Test
    fun strokePointsGetTimesBetweenPenEvents() {
        val c = PenClock()
        // событий нет (начало касания) - запасное «сейчас»
        assertEquals(500L, c.next(500L))
        // пачка: 3 исторические + текущая точка, прошлое событие 1000, текущее 1016
        c.event(1000, 1); assertEquals(1000L, c.next(9999L))
        c.event(1016, 4)
        assertEquals(listOf(1004L, 1008L, 1012L, 1016L), List(4) { c.next(9999L) })
        // стабилизатор досылает точки сверх пачки - время события, не «сейчас»
        assertEquals(1016L, c.next(9999L))
        // событие со временем раньше прошлого (сбой часов) - время не идёт назад
        c.event(900, 2); assertTrue(c.next(0L) >= 1016L)
        c.reset(); assertEquals(42L, c.next(42L))
        // начало штриха по «сейчас» позже времени первых событий - без отрицательного шага скорости
        c.reset(); val t0 = c.next(2000L); c.event(1990, 2)
        assertTrue(c.next(0L) >= t0); assertTrue(c.next(0L) >= t0)
        assertTrue(vm.contains("penClock.event(eventTimeMs, points)"))
        assertTrue(vm.contains("sendDabs(st.begin(p.first * size[0], p.second * size[1], pressure, penClock.next(SystemClock.uptimeMillis())))"))
    }

    @Test
    fun penLatencySummarisesStroke() {
        val l = PenLatency()
        assertNull(l.summary())
        l.event(1000, 1004, 3); l.event(1008, 1030, 5); l.dabs(12); l.dabs(0)
        assertEquals(2, l.events); assertEquals(8, l.points); assertEquals(12L, l.dabs)
        assertEquals(22L, l.maxMs); assertEquals(1, l.late); assertEquals(13f, l.avgMs, 1e-4f)
        assertTrue(l.summary()!!.contains("late(>16ms)=1"))
        l.event(-1, 5, 1); assertEquals(2, l.events)
        l.reset(); assertNull(l.summary())
        assertTrue(src("ui/MainScreen.kt").split("vm.penEvent(c.uptimeMillis, c.historical.size + 1)").size == 3)
        assertTrue(member(vm, "    fun paintUp() {").contains("Log.i(\"VT/Pen\", it)"))
    }

    // ---------------------------------------------------------------- 2. список проектов без N+1

    @Test
    fun projectListUsesStampCachesOffMainThread() {
        val repo = src("data/ProjectRepository.kt")
        val list = member(repo, "    fun list(): List<ProjectMeta> =")
        assertTrue("заголовок - из кэша по времени и размеру project.json", list.contains("metaCache[d.name]?.takeIf { it.first == stamp }"))
        assertTrue("только заголовок, без слоёв и ключей", list.contains("ProjectJson.decodeMeta("))
        assertTrue(member(repo, "    fun sizeOf(id: String): Long {").contains("sizes.get(id, stamp)"))
        val refresh = member(src("ui/AppViewModel.kt"), "    fun refresh() {")
        assertTrue(refresh.contains("withContext(Dispatchers.IO) { repo.list() }"))
        assertTrue(refresh.contains("_sizes.value = withContext(Dispatchers.IO)"))
        assertTrue("повторное обновление отменяет прежнее", refresh.contains("refreshJob?.cancel()"))
    }
}
