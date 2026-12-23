package com.vibetoon

import com.vibetoon.domain.anim.*
import com.vibetoon.domain.element.ElementInsert
import com.vibetoon.domain.model.Affine2D
import com.vibetoon.domain.model.SceneTree
import com.vibetoon.domain.perf.ScrubPreview
import com.vibetoon.domain.project.*
import com.vibetoon.domain.render.CanvasBounds
import com.vibetoon.domain.render.FxBudget
import com.vibetoon.domain.render.ImageTextureSide
import com.vibetoon.domain.render.LayerTransform
import com.vibetoon.domain.render.SceneBuilder
import com.vibetoon.domain.ui.EditorLayout
import com.vibetoon.domain.ui.Glass
import com.vibetoon.domain.ui.GlassSurfacePolicy
import com.vibetoon.nativebridge.LayerInfo
import com.vibetoon.nativebridge.LayerKind
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs

/**
 * Автотесты релиза 0.8.39 (разделы 1–7):
 *  1. Эффекты и их сочетание на 3K-экране (FxBudget, GroupFxBounds/BlurTapPolicy).
 *  2. Символы в кукольной анимации (SymbolMeshAlpha.embedMany, TexAlias + hitTest).
 *  3. Эффекты в .vtelem (камера -> rootId, нормализация слотов EffectTracks, очистка старых ключей).
 *  4. Onion Skin в портретном режиме телефона (forPauseOrScrub, scrubEffective, scrubDecodeSide, ScrubPreview phone).
 *  5. Кости и 2D-контроллеры (BoneBindings, кости в ParamPad, PadKeyEdit copy/paste/duplicate/cycle, "2D" строка).
 *  6. Камера 1:1 + FX + иконка, живая физика, портретные планшеты + мягкое стекло, аудио/видео громкость и mute.
 *  7. Расширенный диалог дубля (LayerClone.Options), 1440p экспорт (ImageTextureSide.forExport), commit() кистей, скорость клипа.
 */
class Release0839Test {

    // ---- Раздел 1: Эффекты и бюджет Play на 3K ----

    @Test
    fun fxBudgetControllerStepsDownUnderSustainedLagAndPreviewKeepsOriginalsIntact() {
        val ctrl = FxBudget.Controller(start = FxBudget.FULL, refreshHz = 60f)
        assertEquals(FxBudget.FULL, ctrl.level)
        assertNull(FxBudget.noticeText(ctrl.level))

        // Проходим разогрев GRACE_TICKS и полное окно устойчивого отставания -> FULL -> LIGHT
        repeat(FxBudget.Controller.GRACE_TICKS) { assertFalse(ctrl.onTick(behind = 3, proxyAtMin = false)) }
        var stepped = false
        repeat(FxBudget.Controller.WINDOW) { if (ctrl.onTick(behind = 3, proxyAtMin = false)) stepped = true }
        assertTrue(stepped)
        assertEquals(FxBudget.LIGHT, ctrl.level)
        assertEquals(FxBudget.ECHO_LIGHT, FxBudget.echoMax(ctrl.level))
        assertNotNull(FxBudget.noticeText(ctrl.level))
        assertTrue(FxBudget.noticeDue(ctrl.level, emptySet()))
        assertFalse(FxBudget.noticeDue(ctrl.level, setOf(FxBudget.LIGHT)))

        // Пока разрешение Play ещё не на минимуме, до HEAVY_OFF не выключает
        repeat(FxBudget.Controller.GRACE_TICKS + FxBudget.Controller.WINDOW) { ctrl.onTick(behind = 4, proxyAtMin = false) }
        assertEquals(FxBudget.LIGHT, ctrl.level)

        // Когда proxyAtMin == true и отставание продолжается -> LIGHT -> HEAVY_OFF
        repeat(FxBudget.Controller.GRACE_TICKS + FxBudget.Controller.WINDOW) { ctrl.onTick(behind = 4, proxyAtMin = true) }
        assertEquals(FxBudget.HEAVY_OFF, ctrl.level)
        assertNotNull(FxBudget.noticeText(ctrl.level))

        val glow = Effect(EffectMath.GLOW, listOf(20f), slot = 0)
        val echo = Effect(EffectMath.FRAME_ECHO, listOf(4f), slot = 1)
        val blur = Effect(EffectMath.MOTION, listOf(16f), slot = 2)
        val fx = mapOf(10 to listOf(glow, echo, blur), 20 to listOf(glow))
        assertTrue(FxBudget.heavyIn(fx))
        assertSame("На уровнях FULL/LIGHT карта эффектов та же", fx, FxBudget.preview(fx, FxBudget.LIGHT))
        val slim = FxBudget.preview(fx, FxBudget.HEAVY_OFF)
        assertEquals(listOf(EffectMath.GLOW), slim.getValue(10).map { it.type })
        assertSame("Слой без отключаемых эффектов сохраняет тот же список для кэша", fx.getValue(20), slim.getValue(20))
    }

    @Test
    fun nativeGroupFxBoundsAndBlurTapPolicyWiredIntoRendererAndCi() {
        val gfb = File("src/main/cpp/render/GroupFxBounds.h").readText()
        val btp = File("src/main/cpp/render/BlurTapPolicy.h").readText()
        val renderer = File("src/main/cpp/render/Renderer.cpp").readText()
        val ci = File("../.github/workflows/android-build.yml").readText()
        assertTrue(gfb.contains("namespace groupbounds"))
        assertTrue(btp.contains("kMaxTaps = 160") && btp.contains("previewCap"))
        assertTrue(renderer.contains("groupbounds::"))
        assertTrue(renderer.contains("uTapCap"))
        assertTrue(ci.contains("GroupFxBoundsTest"))
    }

    // ---- Раздел 2: Символы в кукольной анимации ----

    @Test
    fun symbolMeshAlphaEmbedManyUnionsMultiplePosesWithoutClippingWiderMouth() {
        val outW = 64
        val outH = 64
        val narrow = ByteArray(16 * 16) { 0xFF.toByte() }
        val wide = ByteArray(32 * 16) { 0xFF.toByte() }
        val rNarrow = floatArrayOf(0.375f, 0.375f, 0.25f, 0.25f)
        val rWide = floatArrayOf(0.125f, 0.375f, 0.75f, 0.25f)

        val single = SymbolMeshAlpha.embed(narrow, 16, 16, rNarrow, outW, outH)!!
        val union = SymbolMeshAlpha.embedMany(
            listOf(
                SymbolMeshAlpha.Pose(narrow, 16, 16, rNarrow),
                SymbolMeshAlpha.Pose(wide, 32, 16, rWide)
            ),
            outW, outH
        )!!
        val singleCount = single.count { (it.toInt() and 0xFF) > 0 }
        val unionCount = union.count { (it.toInt() and 0xFF) > 0 }
        assertTrue("Объединённый силуэт поз должен покрывать широкую улыбку ($unionCount > $singleCount)", unionCount > singleCount * 2)
        // Левый край широкой улыбки (x = 10, y = 30) обязан войти в маску автосетки
        assertTrue((union[30 * outW + 10].toInt() and 0xFF) > 0)
    }

    @Test
    fun texAliasHeaderAndDeformedSymbolHitTestAreWired() {
        val alias = File("src/main/cpp/render/TexAlias.h").readText()
        val renderer = File("src/main/cpp/render/Renderer.cpp").readText()
        val glView = File("src/main/java/com/vibetoon/render/VtGLSurfaceView.kt").readText()
        assertTrue(alias.contains("namespace texalias") && alias.contains("uvBounds"))
        assertTrue(renderer.contains("texalias::"))
        assertTrue(glView.contains("aliases") && glView.contains("hitTest"))
    }

    // ---- Раздел 3: Эффекты в .vtelem ----

    @Test
    fun elementInsertPreservesCameraFxNormalizesSlotsAndPurgesStaleTracks() {
        val camId = 100_050
        val childId = 100_051
        val camFxTrack = EffectTracks.id(camId, 2, 0)      // у камеры сохранён валидный слот 2 и ключи по нему
        val childFxTrack = EffectTracks.id(childId, 0, 0)  // у дочернего слоя эффект без назначенного слота (-1 -> 0)
        val src = ProjectData(
            meta = ProjectMeta("el", "Элемент", 1920, 1080, durationFrames = 48),
            media = listOf(
                MediaItem(camId, MediaKind.CAMERA, "Камера", ""),
                MediaItem(childId, MediaKind.IMAGE, "Герой", "assets/h.png", 200, 200, 0f, 0f, 200f, 200f)
            ),
            fx = mapOf(
                camId to listOf(Effect(EffectMath.MOTION, listOf(18f), slot = 2)),
                childId to listOf(Effect(EffectMath.GLOW, listOf(12f), slot = -1))
            ),
            tracks = mapOf(
                camFxTrack to AnimationTrack(camFxTrack, listOf(Keyframe(0, 4f, 0f, 1f, 1f, 0f), Keyframe(12, 24f, 0f, 1f, 1f, 0f))),
                childFxTrack to AnimationTrack(childFxTrack, listOf(Keyframe(0, 10f, 0f, 1f, 1f, 0f)))
            ),
            stackOrder = mapOf(-1 to listOf(camId, childId))
        )

        // В целевом проекте остался старый мусорный трек на id 100_002 (который получит вставленный слой)
        val staleId = EffectTracks.id(100_002, 1, 0)
        val dst = ProjectData(
            meta = ProjectMeta("dst", "Сцена", 1920, 1080, durationFrames = 48),
            base = mapOf(staleId to LayerTransform(dx = 999f)),
            tracks = mapOf(staleId to AnimationTrack(staleId, listOf(Keyframe(3, 999f, 0f, 1f, 1f, 0f)))),
            stackOrder = mapOf(-1 to emptyList())
        )

        val plan = ElementInsert.plan(src, null, ElementInsert.Target(dst, 100_001, emptySet()), "Сцена героя")
        val merged = ElementInsert.merge(dst, plan)

        // Эффект камеры перенесён на rootId со своим слотом 2, и его ключи переехали на rootId (слот 2)
        val rootFx = merged.fx[plan.rootId].orEmpty()
        assertEquals(1, rootFx.size)
        assertEquals(EffectMath.MOTION, rootFx.single().type)
        assertEquals(2, rootFx.single().slot)
        assertNotNull("Ключи эффекта камеры должны перенестись на rootId", merged.tracks[EffectTracks.id(plan.rootId, 2, 0)])

        // Неназначенный слот (-1) дочернего эффекта нормализован в 0, а старый осиротевший трек/base по тому же id вычищен
        val newChild = plan.idMap.getValue(childId)
        assertEquals(0, merged.fx.getValue(newChild).single().slot)
        assertNotNull(merged.tracks[EffectTracks.id(newChild, 0, 0)])
        assertFalse("Осиротевшая дорожка старого слоя должна быть вычищена", merged.tracks.containsKey(EffectTracks.id(newChild, 1, 0)))
        assertFalse("Осиротевшая база старого слоя должна быть вычищена", merged.base.containsKey(EffectTracks.id(newChild, 1, 0)))
    }

    // ---- Раздел 4: Калька (Onion Skin) в портрете телефона ----

    @Test
    fun onionSkinHidesStaleSlotOnPauseCapsScrubDepthAndUsesHalfResDecode() {
        // Пока слот призрака ещё не загружен новым рисунком (slotCurrent = false), запасная текстура обязана быть HIDE, а не OWN
        val raw = OnionPlayback.alias(playing = false, playTex = 77, slotCurrent = false, live = false)
        assertEquals(OnionPlayback.Alias(77, OnionPlayback.OWN), raw)
        val safe = OnionPlayback.forPauseOrScrub(raw, slotCurrent = false, live = false)
        assertEquals(OnionPlayback.Alias(77, OnionPlayback.HIDE), safe)
        assertEquals(OnionPlayback.Alias(OnionPlayback.OWN, OnionPlayback.HIDE), OnionPlayback.forPauseOrScrub(null, slotCurrent = false, live = false))
        assertEquals(raw, OnionPlayback.forPauseOrScrub(raw, slotCurrent = true, live = false))

        val deep = OnionSettings(before = 4, after = 4, playLight = true)
        val scrubbed = OnionPlayback.scrubEffective(deep, scrubbing = true)
        assertEquals(1, scrubbed.before)
        assertEquals(1, scrubbed.after)
        assertEquals(deep, OnionPlayback.scrubEffective(deep, scrubbing = false))

        assertEquals(1024, OnionPlayback.scrubDecodeSide(2048))
        assertEquals(256, OnionPlayback.scrubDecodeSide(300))

        // На телефоне (largeScreen = false) при включённой кальке скраб-буфер облегчается до 0.65f вместо 1f
        val phoneWithOnion = ScrubPreview.scale(largeScreen = false, tier = com.vibetoon.domain.perf.DeviceTier.Tier.HIGH, thermalDegraded = false, onionActive = true)
        val phoneNoOnion = ScrubPreview.scale(largeScreen = false, tier = com.vibetoon.domain.perf.DeviceTier.Tier.HIGH, thermalDegraded = false, onionActive = false)
        assertEquals(0.65f, phoneWithOnion, 1e-4f)
        assertEquals(1f, phoneNoOnion, 1e-4f)
    }

    // ---- Раздел 5: Кости и 2D-контроллеры ----

    @Test
    fun boneBindingsCarryMultiSelectionAndUnbindSingleCleanly() {
        val carried = BoneBindings.carryForBind(
            selection = setOf(10, 11, 50, 999),
            bindable = setOf(10, 11, 12),
            currentLasso = setOf(12)
        )
        assertEquals(setOf(10, 11), carried)
        // Если глобальное выделение не содержит привязываемых слоёв, сохраняется прежний выбор Лассо
        assertEquals(setOf(12), BoneBindings.carryForBind(setOf(999), setOf(10, 11, 12), setOf(12)))

        val links = mapOf(10 to 1, 11 to 1)
        val skins = mapOf(10 to mapOf(1 to 0.7f, 2 to 0.3f))
        val (links1, skins1) = BoneBindings.unbind(boneId = 1, layerId = 10, links = links, skins = skins)!!
        assertFalse(links1.containsKey(10))
        assertEquals(setOf(2), skins1.getValue(10).keys)
    }

    @Test
    fun paramPadSupportsBoneTransformsAndCopyPasteDuplicateCycleKeys() {
        val boneId = BONE_ID_BASE + 7
        var pad = ParamPad(
            id = 1,
            name = "Шея",
            targets = emptyList(),
            x = PadAxis("X", divisions = 2, value = 0f, keys = listOf(
                PadKey(frame = 0, value = 0f),
                PadKey(frame = 6, value = 1f),
                PadKey(frame = 12, value = 0f)
            )),
            y = PadAxis("Y", divisions = 0, value = 0f)
        ).withRestXf(boneId)
        assertTrue(boneId in pad.layers)

        // Записываем на правый узел (n = 2, т.е. u = 1) поворот кости на +0.45 рад и сдвиг dx = 12
        val rest = LayerTransform()
        val posed = LayerTransform(dx = 12f, dy = -4f, rotation = 0.45f)
        pad = pad.withXform(boneId, n = 0, xf = PadXf.of(rest, rest))
        pad = pad.withXform(boneId, n = 2, xf = PadXf.of(rest, posed))
        val evalAtRight = PadXf.apply(rest, ParamPadRig.xformOf(pad, boneId, u = 1f, v = 0f))
        assertEquals(0.45f, evalAtRight.rotation, 1e-3f)
        assertEquals(12f, evalAtRight.dx, 1e-3f)

        // Копирование и вставка ключей 2D-контроллера
        val refs01 = setOf(PadKeyRef(1, 0, 0), PadKeyRef(1, 0, 6))
        val clip = PadKeyEdit.copy(listOf(pad), refs01)
        assertNotNull(clip)
        assertEquals(2, clip!!.size)

        val (pastedPads, pastedSel) = PadKeyEdit.paste(listOf(pad), clip, atFrame = 20, maxFrame = 120)!!
        assertEquals(setOf(PadKeyRef(1, 0, 20), PadKeyRef(1, 0, 26)), pastedSel)
        assertEquals(0f, pastedPads.single().x.keyAt(20)!!.value, 1e-4f)
        assertEquals(1f, pastedPads.single().x.keyAt(26)!!.value, 1e-4f)

        // Бесшовное повторение замкнутого цикла [0 -> 0, 6 -> 1, 12 -> 0] ×3 без дублирования стыкового кадра 12
        val cycleRefs = setOf(PadKeyRef(1, 0, 0), PadKeyRef(1, 0, 6), PadKeyRef(1, 0, 12))
        val (cycledPads, _) = PadKeyEdit.duplicate(listOf(pad), cycleRefs, maxFrame = 120, copies = 3)!!
        assertEquals(listOf(0, 6, 12, 18, 24, 30, 36, 42, 48), cycledPads.single().x.keys.map { it.frame })
    }

    // ---- Раздел 6: Камера, физика, портретный планшет, аудио/видео ----

    @Test
    fun cameraDragFollowsFingerOneToOneAcrossZoomAndRotationAndCameraFxWrapsScene() {
        val (dxZoom, dyZoom) = CanvasBounds.cameraDragDelta(100f, -40f, scale = 2f, rotation = 0f)
        assertEquals(-50f, dxZoom, 1e-3f)
        assertEquals(20f, dyZoom, 1e-3f)

        val (dxRot, dyRot) = CanvasBounds.cameraDragDelta(100f, 0f, scale = 1f, rotation = (PI / 2).toFloat())
        assertEquals(0f, dxRot, 1e-3f)
        assertEquals(-100f, dyRot, 1e-3f)

        // Эффект на камере оборачивает всю сцену в OP_BEGIN_GROUP(camId, ..., FLAG_GROUP_FX) .. OP_END_GROUP
        val camId = 100_099
        val layers = listOf(
            LayerInfo(id = 1, name = "Фон", x = 0, y = 0, width = 100, height = 100, opacity = 1f, isVisible = true, kindCode = 0, parentId = -1, blendMode = "norm", isClipped = false)
        )
        val camRec = EffectMath.records(listOf(Effect(EffectMath.MOTION, listOf(16f))), 0f)
        val scene = SceneBuilder.buildTree(
            roots = SceneTree.build(layers),
            canvasWidth = 1920,
            canvasHeight = 1080,
            transforms = mapOf(camId to LayerTransform()),
            fx = mapOf(camId to camRec),
            cameraId = camId
        )
        assertTrue(scene.ops.isNotEmpty() && scene.ops[0] == SceneBuilder.OP_BEGIN_GROUP)
        assertEquals(camId, scene.ops[1])
        assertTrue((scene.ops[3] and SceneBuilder.FLAG_GROUP_FX) != 0)
        assertEquals(SceneBuilder.OP_END_GROUP, scene.ops[scene.ops.size - 4])
    }

    @Test
    fun portraitTabletUsesBottomSheetAndSidePanelSoftGlassAndAudioControlsWired() {
        val tabletPortrait = EditorLayout.of(widthDp = 800f, heightDp = 1280f, leftHanded = false)
        assertFalse(tabletPortrait.phone)
        assertTrue(tabletPortrait.portrait)
        assertTrue("Планшет в портрете должен использовать выдвижное нижнее окно", tabletPortrait.bottomSheet)
        assertFalse("На планшете верхняя панель инструментов остаётся сверху", tabletPortrait.toolbarBottom)

        val tabletLandscape = EditorLayout.of(widthDp = 1280f, heightDp = 800f, leftHanded = false)
        assertFalse(tabletLandscape.bottomSheet)

        assertTrue(GlassSurfacePolicy.Preset.SIDE_PANEL.fillAlpha >= Glass.GLASS_ALPHA)
        assertEquals(Glass.SOLID_ALPHA, GlassSurfacePolicy.panelAlpha(GlassSurfacePolicy.Preset.SIDE_PANEL, 14, glassActive = false), 1e-4f)

        val shell = File("src/main/java/com/vibetoon/ui/shell/EditorShell.kt").readText()
        val phys = File("src/main/java/com/vibetoon/ui/PadPhysicsDialog.kt").readText()
        assertTrue(shell.contains("В видео нет звуковой дорожки"))
        assertTrue(shell.contains("vm.setMuted(") && shell.contains("vm.setVolumeKey("))
        assertTrue(phys.contains("autoWavePlay"))
        assertTrue(phys.contains("it.inX, it.inY, it.inXDir, it.inYDir, it.segs, it.outs, it.breath"))
    }

    // ---- Раздел 7: Расширенный дубль, экспорт 1440p, commit() кистей, скорость клипа ----

    @Test
    fun duplicateOptionsExportTextureSideAndPersistenceFixesWork() {
        assertFalse(LayerClone.shouldAsk(10, emptyMap(), hasEffects = false, hasDeformers = false))
        assertTrue(LayerClone.shouldAsk(10, emptyMap(), hasEffects = true, hasDeformers = false))
        assertTrue(LayerClone.shouldAsk(10, emptyMap(), hasEffects = false, hasDeformers = true))
        assertEquals(LayerClone.Options(false, false, false), LayerClone.Options.CLEAN)

        assertEquals(2048, ImageTextureSide.forImage(maxTex = 4096, lowRam = false, canvasW = 1920, canvasH = 1080))
        assertEquals(2560, ImageTextureSide.forExport(maxTex = 4096, lowRam = false, canvasW = 1920, canvasH = 1080, exportW = 2560, exportH = 1440))
        val (symW, symH) = ImageTextureSide.symbolExportDims(canvasW = 1920, canvasH = 1080, exportW = 2560, exportH = 1440)
        assertEquals(5120, symW)
        assertEquals(2880, symH)
        assertEquals(2048, ImageTextureSide.forExport(maxTex = 4096, lowRam = true, canvasW = 1920, canvasH = 1080, exportW = 2560, exportH = 1440))

        val vm = File("src/main/java/com/vibetoon/ui/MainViewModel.kt").readText()
        val gradle = File("build.gradle.kts").readText()
        // 0.8.40: версия растёт дальше - проверяем, что не ниже 0.8.39 (119)
        val code = Regex("versionCode = (\\d+)").find(gradle)!!.groupValues[1].toInt()
        assertTrue(code >= 119)
        assertTrue(Regex("versionName = \"0\\.8\\.(\\d+)\"").find(gradle)!!.groupValues[1].toInt() >= 39)
        assertTrue(vm.contains("putString(com.vibetoon.domain.paint.BrushExchange.PREF_KEY, json).commit()"))
        assertTrue(vm.contains("putString(com.vibetoon.domain.paint.BrushLibrary.PREF_GROUPS, com.vibetoon.domain.paint.BrushLibrary.encodeGroups(g)).commit()"))
        assertTrue(vm.contains("upgradeImagesForExport(exportW, exportH)"))
    }
}
