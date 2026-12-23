package com.vibetoon

import com.vibetoon.domain.anim.AnimationTrack
import com.vibetoon.domain.anim.BoneBranch
import com.vibetoon.domain.anim.Keyframe
import com.vibetoon.domain.anim.Mesh
import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadDrive
import com.vibetoon.domain.anim.PadEase
import com.vibetoon.domain.anim.PadKey
import com.vibetoon.domain.anim.PadTarget
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.PhysEval
import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PhysOut
import com.vibetoon.domain.anim.PhysSeg
import com.vibetoon.domain.anim.Pin
import com.vibetoon.domain.anim.SymbolMeshAlpha
import com.vibetoon.domain.anim.WarpMath
import com.vibetoon.domain.element.ElementInsert
import com.vibetoon.domain.element.ElementPreview
import com.vibetoon.domain.element.ElementStore
import com.vibetoon.domain.input.StylusLatency
import com.vibetoon.domain.model.LayerProps
import com.vibetoon.domain.paint.ColorWheelGeom
import com.vibetoon.domain.project.BONE_ID_BASE
import com.vibetoon.domain.project.Bone
import com.vibetoon.domain.project.FrameCell
import com.vibetoon.domain.project.FrameClipboard
import com.vibetoon.domain.project.FrameDupLink
import com.vibetoon.domain.project.FrameGroup
import com.vibetoon.domain.project.FramePick
import com.vibetoon.domain.project.FrameRipple
import com.vibetoon.domain.project.MEDIA_ID_BASE
import com.vibetoon.domain.project.MediaItem
import com.vibetoon.domain.project.MediaKind
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.project.ProjectJson
import com.vibetoon.domain.project.ProjectMeta
import com.vibetoon.domain.render.LayerTransform
import com.vibetoon.domain.render.SceneBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 0.8.32: элементы (группы VibeToon в PSD, превью), физика XY, круг цвета, кости, кадры, перо, автосетка символа. */
class Release0832Test {
    private fun src(path: String) = File("src/main/java/com/vibetoon/$path").readText()

    // ---------------------------------------------------------------- 1. элемент: группа VibeToon поверх PSD

    private val face = MEDIA_ID_BASE - 1          // группа «Лицо», собранная в VibeToon из слоя PSD (id 99 999)
    private val eye = 100_010                     // нарисованный в VibeToon слой в группе
    private val mouthGroup = 100_011              // вложенная медиа-группа
    private val mouth = 100_012

    private fun psdLayers() = listOf(
        com.vibetoon.nativebridge.LayerInfo(0, "Тело", 10, 20, 100, 50, 1f, true, 0, 2, "norm", false),
        com.vibetoon.nativebridge.LayerInfo(1, "Голова", 30, 10, 40, 40, 1f, true, 0, 2, "norm", false),
        com.vibetoon.nativebridge.LayerInfo(2, "Персонаж", 0, 0, 0, 0, 1f, true, 1, -1, "pass", false)
    )

    private fun character(): ProjectData {
        val media = listOf(
            MediaItem(face, MediaKind.GROUP, "Лицо", ""),
            MediaItem(eye, MediaKind.IMAGE, "Глаз", "assets/eye.png", 20, 10, 40f, 30f, 20f, 10f),
            MediaItem(mouthGroup, MediaKind.GROUP, "Рот", ""),
            MediaItem(mouth, MediaKind.IMAGE, "Губы", "assets/mouth.png", 20, 8, 40f, 50f, 20f, 8f)
        )
        return ProjectData(
            ProjectMeta("e", "Персонаж", 400, 400),
            psd = com.vibetoon.domain.project.PsdRef("assets/source.psd", "a.psd", 200, 200),
            media = media,
            regroup = listOf(face to 2, 1 to face, eye to face, mouthGroup to face, mouth to mouthGroup),
            stackOrder = mapOf(-1 to listOf(2), 2 to listOf(0, face), face to listOf(mouthGroup, 1, eye), mouthGroup to listOf(mouth)),
            layerProps = mapOf(
                face to LayerProps(blend = "scrn", opacity = 0.9f),
                eye to LayerProps(blend = "mul ", clip = true, mask = mouth),
                1 to LayerProps(blend = "over")
            ),
            warps = setOf(face),
            base = mapOf(face to LayerTransform(dx = 5f), WarpMath.pointId(face, 3) to LayerTransform(dx = 2f)),
            tracks = mapOf(face to AnimationTrack(face, listOf(Keyframe.of(0, LayerTransform()), Keyframe.of(10, LayerTransform(dx = 3f))))),
            meshes = mapOf(eye to Mesh(floatArrayOf(0f, 0f, 20f, 0f, 0f, 10f), intArrayOf(0, 1, 2))),
            pins = mapOf(mouth to listOf(Pin(0.5f, 0.5f))),
            bones = listOf(Bone(BONE_ID_BASE, "Шея", 0f, 0f, 10f, 0f), Bone(BONE_ID_BASE + 1, "Челюсть", 10f, 0f, 20f, 0f, rotInherit = 0.4f)),
            links = mapOf(BONE_ID_BASE + 1 to BONE_ID_BASE),
            skins = mapOf(mouth to mapOf(BONE_ID_BASE + 1 to 1f)),
            paramPads = listOf(ParamPad(0, "Лицо", listOf(PadTarget(face), PadTarget(eye, 3)), PadAxis("X", 2), PadAxis("Y", 0)))
        )
    }

    private fun target() = ProjectData(ProjectMeta("dst", "Сцена", 400, 400, durationFrames = 120),
        media = listOf(MediaItem(100_000, MediaKind.IMAGE, "Фон", "assets/bg.png", 10, 10, 0f, 0f, 10f, 10f)),
        stackOrder = mapOf(-1 to listOf(100_000)))

    private fun planCharacter(): ElementInsert.Plan {
        val fit = com.vibetoon.domain.project.ProjectMath.fit(200, 200, 400, 400)   // масштаб 2
        return ElementInsert.plan(character(), ElementInsert.PsdPart(psdLayers(), fit), ElementInsert.Target(target(), 100_001, emptySet()), "Персонаж")
    }

    @Test
    fun vibeToonGroupOverPsdSurvivesInsertWithChildrenAndProps() {
        val plan = planCharacter()
        val f = plan.fragment
        val nFace = plan.idMap[face]
        assertNotNull("группа «Лицо» потеряна", nFace)
        assertTrue(nFace!! >= MEDIA_ID_BASE)
        val g = f.media.first { it.id == nFace }
        assertEquals(MediaKind.GROUP, g.kind); assertEquals("Лицо", g.name)
        val parent = f.regroup.toMap()
        val head = f.media.first { it.name == "Голова" }
        assertEquals(MediaKind.IMAGE, head.kind)
        assertEquals(nFace, parent[head.id])
        assertEquals(nFace, parent[plan.idMap.getValue(eye)])
        assertEquals(nFace, parent[plan.idMap.getValue(mouthGroup)])
        assertEquals(plan.idMap.getValue(mouthGroup), parent[plan.idMap.getValue(mouth)])
        assertEquals(plan.idMap.getValue(2), parent[nFace])
        // порядок детей группы сохранён
        assertEquals(listOf(plan.idMap.getValue(mouthGroup), head.id, plan.idMap.getValue(eye)), f.stackOrder[nFace])
        // наложение, маска, обтравка
        assertEquals("scrn", f.layerProps.getValue(nFace).blend)
        assertEquals(0.9f, f.layerProps.getValue(nFace).opacity, 1e-4f)
        val pe = f.layerProps.getValue(plan.idMap.getValue(eye))
        assertEquals("mul ", pe.blend); assertTrue(pe.clip); assertEquals(plan.idMap.getValue(mouth), pe.mask)
        assertEquals("over", f.layerProps.getValue(head.id).blend)
        // деформеры, булавки, кости, контроллер
        assertTrue(nFace in f.warps)
        assertNotNull(f.base[WarpMath.pointId(nFace, 3)])
        assertNotNull(f.meshes[plan.idMap.getValue(eye)])
        assertNotNull(f.pins[plan.idMap.getValue(mouth)])
        assertEquals(setOf(nFace, plan.idMap.getValue(eye)), f.paramPads.single().targets.map { it.layer }.toSet())
        assertEquals(0.4f, f.bones.first { it.name == "Челюсть" }.rotInherit, 1e-6f)
        assertEquals(f.bones.first { it.name == "Шея" }.id, f.links[f.bones.first { it.name == "Челюсть" }.id])
        assertEquals(setOf(f.bones.first { it.name == "Челюсть" }.id), f.skins.getValue(plan.idMap.getValue(mouth)).keys)
        // группа живёт в координатах PSD: её сдвиг и ключи переведены вписыванием (x2)
        assertEquals(10f, f.base.getValue(nFace).dx, 1e-4f)
        assertEquals(6f, f.tracks.getValue(nFace).keys[1].dx, 1e-4f)
        assertEquals(0, plan.skipped)
        assertTrue(f.media.all { it.id >= MEDIA_ID_BASE })
    }

    @Test
    fun mergedCharacterRoundTripsAndKeepsOriginalUntouched() {
        val before = ProjectJson.encode(character())
        val dst = target()
        val plan = planCharacter()
        val merged = ElementInsert.merge(dst, plan)
        assertEquals(before, ProjectJson.encode(character()))
        val back = ProjectJson.decode(ProjectJson.encode(merged)).getOrThrow()
        assertEquals(ProjectJson.encode(merged), ProjectJson.encode(back))
        val nFace = plan.idMap.getValue(face)
        assertTrue(back.media.any { it.id == nFace && it.kind == MediaKind.GROUP })
        assertEquals(listOf(100_000, plan.rootId), back.stackOrder[-1])
        // дерево слоёв проекта после вставки: группа «Лицо» на месте, внутри три узла
        val tree = ElementInsert.layersOf(back, null)
        assertEquals(3, tree.count { it.parentId == nFace })
    }

    @Test
    fun physicsGroupsAreInsertedOnceAndBoundToNewPads() {
        val s = character().copy(padPhysics = listOf(PhysGroup(1, "Волосы", 0, outs = listOf(PhysOut(0, 0, 0)))))
        val dst = target().copy(paramPads = listOf(ParamPad(0, "Свой", emptyList(), PadAxis("X", 2), PadAxis("Y", 0))),
            padPhysics = listOf(PhysGroup(1, "Своя", 0, outs = listOf(PhysOut(0, 0, 0)))))
        val plan = ElementInsert.plan(s, null, ElementInsert.Target(dst, 100_001, emptySet()), "x")
        val merged = ElementInsert.merge(dst, plan)
        assertEquals(2, merged.padPhysics.size)
        assertEquals(merged.padPhysics.size, merged.padPhysics.map { it.id }.toSet().size)
        val ins = merged.padPhysics.last()
        assertEquals(1, ins.input)
        assertEquals(listOf(1), ins.outs.map { it.pad })
        assertEquals(0, merged.padPhysics.first().input)   // своя группа проекта не тронута
    }

    @Test
    fun physicsLimitIsFifty() {
        assertEquals(50, PhysMath.MAX_GROUPS)
        val lesson = src("ui/projects/TutorialsScreen.kt")
        assertTrue(lesson.contains("до 50 групп"))
        assertTrue(src("domain/element/ElementInsert.kt").contains("(предел 50)"))
    }

    // ---------------------------------------------------------------- превью элемента

    @Test
    fun elementPreviewIsMadeWhenMissingOrStale() {
        assertTrue(ElementPreview.needsPreview(false, 0, 0, 0))
        assertTrue(ElementPreview.needsPreview(true, 0, 100, 100))
        assertFalse(ElementPreview.needsPreview(true, 10, 100_000, 100_000))
        assertTrue(ElementPreview.needsPreview(true, 10, 0, ElementPreview.STALE_MS + 1))
        assertEquals(480 to 240, ElementPreview.size(2000, 1000))
        assertEquals(100 to 50, ElementPreview.size(100, 50))
        val root = File(System.getProperty("java.io.tmpdir"), "vt0832_" + System.nanoTime())
        var made = 0
        val store = ElementStore(File(root, "elements"), previewMaker = { _, _, out -> made++; out.writeBytes(byteArrayOf(1, 2, 3)); true })
        val meta = store.create(ProjectMeta(com.vibetoon.domain.element.ElementIds.newId("00000001"), "Кот", 300, 300, createdAt = 1, updatedAt = 1))
        assertTrue(store.previewStale(meta.id))
        assertEquals(listOf(meta.id), store.staleIds())
        assertTrue(store.ensurePreview(meta.id))
        assertFalse(store.previewStale(meta.id))
        assertFalse(store.ensurePreview(meta.id))           // свежее превью не перерисовывается
        assertTrue(store.ensurePreview(meta.id, force = true))
        assertTrue(store.list().single().preview != null)
        root.deleteRecursively()
    }

    @Test
    fun elementPreviewPlanDrawsVisibleLayersOnly() {
        val s = ProjectData(ProjectMeta("e", "x", 960, 480), media = listOf(
            MediaItem(100_000, MediaKind.IMAGE, "A", "assets/a.png", 10, 10, 0f, 0f, 10f, 10f),
            MediaItem(100_001, MediaKind.IMAGE, "B", "assets/b.png", 10, 10, 0f, 0f, 10f, 10f)
        ), layerProps = mapOf(100_001 to LayerProps(visible = false)))
        val p = ElementPreview.plan(s, null, com.vibetoon.domain.model.Affine2D.IDENTITY)
        assertEquals(480, p.width); assertEquals(240, p.height)
        assertEquals(listOf(100_000), p.draws.map { it.id })
    }

    // ---------------------------------------------------------------- 2. физика: XY-ключи без рывков

    private fun hairOutput(ease: Int, twice: Boolean = false): FloatArray {
        val keys = listOf(0 to 0f, 12 to 0.5f, 24 to 1f, 36 to 0.5f, 48 to 0f).map { PadKey(it.first, it.second, ease) }
        val a = ParamPad(1, "head", emptyList(), PadAxis("X", 2, emptyList(), 0.5f, keys), PadAxis("Y", 2, emptyList(), 0.5f))
        val b = ParamPad(2, "hair", emptyList(), PadAxis("X", 2, emptyList(), 0.5f), PadAxis("Y", 0))
        val g = PhysGroup(1, "g", 1, listOf(PhysSeg()), listOf(PhysOut(2, 0, 0)))
        val ev = PhysEval(); ev.loopFrames = 60
        val d = PadDrive(); val out = FloatArray(60)
        for (f in 0 until 60) {
            ev.drive(listOf(a, b), listOf(g), 24, f, d)
            if (twice) ev.drive(listOf(a, b), listOf(g), 24, f, d)
            out[f] = d.u(b, f.toFloat())
        }
        return out
    }

    private fun maxJerk(out: FloatArray): Float = (2 until out.size).maxOf { kotlin.math.abs(out[it] - 2 * out[it - 1] + out[it - 2]) }

    @Test
    fun linearKeysLeftCenterRightDoNotJoltHair() {
        // до 0.8.32 на стыке ключей LINEAR скачок второй разности был 0.0635, после сглаживания толчка - около 0.029
        val lin = hairOutput(PadEase.LINEAR)
        assertTrue("jerk ${maxJerk(lin)}", maxJerk(lin) < 0.035f)
        assertTrue(maxJerk(hairOutput(PadEase.SMOOTH)) < 0.02f)
        assertTrue(maxJerk(hairOutput(PadEase.EASE_IN_OUT)) < 0.035f)
        assertTrue(lin.any { kotlin.math.abs(it - 0.5f) > 0.01f })   // физика при этом работает
        assertTrue(lin.all { it.isFinite() })
    }

    @Test
    fun repeatedEvaluationOfSameFrameDoesNotDoubleApplyPhysics() {
        val once = hairOutput(PadEase.LINEAR)
        val twice = hairOutput(PadEase.LINEAR, twice = true)
        for (i in once.indices) assertEquals("frame $i", once[i], twice[i], 1e-5f)
    }

    // ---------------------------------------------------------------- 3. круг цвета

    @Test
    fun wheelDiamondMapsCornersAndRoundTrips() {
        val size = 260f
        val hd = ColorWheelGeom.halfDiag(size)
        val (s0, v0) = ColorWheelGeom.svAt(0f, -hd, size)        // верхний угол - белый
        assertEquals(0f, s0, 0.01f); assertEquals(1f, v0, 0.01f)
        val (s1, v1) = ColorWheelGeom.svAt(hd, 0f, size)         // правый - чистый оттенок
        assertEquals(1f, s1, 0.01f); assertEquals(1f, v1, 0.01f)
        val (_, v2) = ColorWheelGeom.svAt(0f, hd, size)          // нижний - чёрный
        assertEquals(0f, v2, 0.01f)
        for (s in listOf(0f, 0.25f, 0.6f, 1f)) for (v in listOf(0f, 0.3f, 1f)) {
            val (x, y) = ColorWheelGeom.svPoint(s, v, size)
            val (bs, bv) = ColorWheelGeom.svAt(x, y, size)
            assertEquals(s, bs, 1e-3f); assertEquals(v, bv, 1e-3f)
        }
        assertEquals(ColorWheelGeom.Zone.SQUARE, ColorWheelGeom.zone(0f, 0f, size))
        assertEquals(ColorWheelGeom.Zone.RING, ColorWheelGeom.zone(size * 0.46f, 0f, size))
        assertEquals(ColorWheelGeom.Zone.NONE, ColorWheelGeom.zone(size, size, size))
        assertEquals(0f, ColorWheelGeom.hueAt(1f, 0f), 0.01f)
        assertEquals(90f, ColorWheelGeom.hueAt(0f, 1f), 0.01f)
        assertEquals(255, ColorWheelGeom.step(255, 1, 255)); assertEquals(0, ColorWheelGeom.step(0, -1, 255)); assertEquals(11, ColorWheelGeom.step(10, 1, 255))
        assertEquals(50, ColorWheelGeom.opacityPercent(0.5f)); assertEquals(0.01f, ColorWheelGeom.opacityOf(0), 1e-6f)
        assertEquals(listOf("Палитра", "RGB", "HSB"), ColorWheelGeom.TABS.map { ColorWheelGeom.tabLabel(it) })
    }

    @Test
    fun everyColorEntryUsesTheSinglePicker() {
        val picker = src("ui/inspector/ColorPicker.kt")
        assertTrue(picker.contains("ColorWheelGeom.svAt"))
        assertTrue(picker.contains("ModeTabs()"))
        assertTrue(picker.contains("OpacityRow("))
        assertTrue(picker.contains("StepButton(\"−\""))
        assertTrue(picker.contains("val click by rememberUpdatedState(onClick)"))
        for (f in listOf("ui/shell/EditorShell.kt", "ui/ColorWindowOverlay.kt", "ui/inspector/InspectorPanel.kt", "ui/shell/ProjectBackgroundSection.kt"))
            assertTrue(f, src(f).contains("ColorPickerDialog("))
        assertTrue(src("ui/shell/EditorShell.kt").contains("onOpacity"))
    }

    // ---------------------------------------------------------------- 4. кости: ветвление и наследование поворота

    private fun bone(id: Int, hx: Float, hy: Float, tx: Float, ty: Float) = Bone(BONE_ID_BASE + id, "b$id", hx, hy, tx, ty)

    @Test
    fun threeBranchesFromOnePoint() {
        val pelvis = bone(0, 0f, 0f, 0f, -50f)
        var bones = listOf(pelvis)
        val links = HashMap<Int, Int>()
        for ((k, end) in listOf(0f to -150f, -60f to -120f, 60f to -120f).withIndex()) {
            val a = BoneBranch.attach(bones, links, null, 0, 4f, -52f)   // рядом с концом таза
            assertEquals(pelvis.id, a.parent); assertEquals(0f, a.x, 0f); assertEquals(-50f, a.y, 0f); assertFalse(a.sibling)
            val b = Bone(BONE_ID_BASE + 1 + k, "v$k", a.x, a.y, end.first, end.second)
            links[b.id] = a.parent!!
            bones = bones + b
        }
        assertEquals(3, BoneBranch.children(bones, links, pelvis.id).size)
        // у сустава ребёнка - сестра (тот же родитель)
        val s = BoneBranch.attach(bones, links, null, 0, 1f, -49f + 0.5f)
        assertEquals(pelvis.id, s.parent)
        // далеко от костей - корневая
        assertNull(BoneBranch.attach(bones, links, null, 0, 500f, 500f).parent)
        // выбранная кость - в приоритете у своего конца
        val sel = bones[2]
        assertEquals(sel.id, BoneBranch.attach(bones, links, sel, 0, sel.tx + 1f, sel.ty).parent)
        // кость другого слоя костей не цепляется
        assertNull(BoneBranch.attach(bones, links, null, 7, 4f, -52f).parent)
    }

    @Test
    fun inheritanceModesAndClamp() {
        val b = bone(1, 0f, 0f, 1f, 0f)
        assertEquals(BoneBranch.Inherit.FULL, BoneBranch.mode(b))
        val p = BoneBranch.withMode(b, BoneBranch.Inherit.PARTIAL, 0.3f)
        assertEquals(BoneBranch.Inherit.PARTIAL, BoneBranch.mode(p)); assertEquals(0.3f, BoneBranch.share(p), 1e-6f)
        val n = BoneBranch.withMode(p, BoneBranch.Inherit.NONE)
        assertEquals(BoneBranch.Inherit.NONE, BoneBranch.mode(n)); assertEquals(0f, BoneBranch.share(n), 0f)
        assertEquals(1f, BoneBranch.share(BoneBranch.withMode(n, BoneBranch.Inherit.FULL)), 0f)
        assertEquals(BoneBranch.PARTIAL_DEFAULT, BoneBranch.partialShare(Float.NaN), 0f)
        assertEquals(BoneBranch.PARTIAL_DEFAULT, BoneBranch.partialShare(1f), 0f)
        assertEquals(mapOf(p.id to 0.3f), BoneBranch.partialShares(listOf(b, p, n)))
        assertEquals(0f, BoneBranch.dropAngle(1f, 1f), 0f)
        assertEquals(1f, BoneBranch.dropAngle(1f, 0f), 0f)
        assertEquals(0.5f, BoneBranch.dropAngle(1f, 0.5f), 1e-6f)
    }

    @Test
    fun partialRotationInSceneAndJson() {
        val upper = BONE_ID_BASE + 1; val lower = BONE_ID_BASE + 2
        val heads = mapOf(upper to (0f to 0f), lower to (100f to 0f))
        val t = mapOf(upper to LayerTransform(rotation = (Math.PI / 2).toFloat()))
        fun tail(share: Map<Int, Float>, indep: Set<Int> = emptySet()): Pair<Float, Float> {
            val d = SceneBuilder.buildTree(emptyList(), 1000, 1000, t, links = mapOf(lower to upper), bones = heads, independentBones = indep, boneRotInherit = share)
                .boneDeltas.getValue(lower)
            return d.applyX(200f, 0f) to d.applyY(200f, 0f)
        }
        val (fx, fy) = tail(emptyMap())
        assertEquals(0f, fx, 0.01f); assertEquals(200f, fy, 0.01f)            // полное: хвост повернулся на 90°
        val (nx, ny) = tail(emptyMap(), setOf(lower))
        assertEquals(100f, nx, 0.01f); assertEquals(100f, ny, 0.01f)          // нет: сустав уехал в (0,100), направление по X
        val (px, py) = tail(mapOf(lower to 0.5f))                               // частичное: 45°
        val r = 100f / kotlin.math.sqrt(2f)
        assertEquals(r, px, 0.05f); assertEquals(100f + r, py, 0.05f)
        // JSON: доля сохраняется, полное не пишется, старый файл - полное
        val meta = ProjectMeta("p", "n", 100, 100)
        val bones = listOf(Bone(upper, "a", 0f, 0f, 1f, 0f), Bone(lower, "b", 1f, 0f, 2f, 0f, rotInherit = 0.25f))
        val json = ProjectJson.encode(ProjectData(meta, bones = bones))
        assertEquals(1, Regex("\"ri\"").findAll(json).count())
        assertEquals(bones, ProjectJson.decode(json).getOrThrow().bones)
        val old = ProjectJson.decode(json.replace(Regex(",\\s*\"ri\"\\s*:\\s*[0-9.]+"), "")).getOrThrow()
        assertEquals(1f, old.bones[1].rotInherit, 0f)
    }

    @Test
    fun echoCopiesKeepPartialRotation() {
        val b1 = BONE_ID_BASE + 1; val b2 = BONE_ID_BASE + 2; val layer = 100_000
        val copies = listOf(com.vibetoon.domain.anim.FrameEcho.Copy(com.vibetoon.domain.anim.FrameEcho.GROUP_MEDIA_BASE, layer, 3, 0.5f, 0f, 0f, 0f, 0f))
        val rig = com.vibetoon.domain.anim.EchoRig.build(copies, mapOf(b2 to b1), mapOf(layer to mapOf(b2 to 1f)),
            mapOf(b1 to (0f to 0f), b2 to (10f to 0f)), mapOf(b1 to (10f to 0f), b2 to (20f to 0f)), emptySet(), { true }, partial = mapOf(b2 to 0.3f))
        val v2 = rig.drivers.first { it.src == b2 }.id
        assertEquals(mapOf(v2 to 0.3f), rig.partial)
        assertTrue(src("ui/MainViewModel.kt").contains("EchoRig.merge(tweenBoneShares("))
    }

    @Test
    fun boneUiAndViewModelWiring() {
        val vm = src("ui/MainViewModel.kt")
        assertTrue(vm.contains("fun setBoneInherit("))
        assertTrue(vm.contains("BoneBranch.attach("))
        assertTrue(vm.contains("BoneBranch.partialShares("))
        val shell = src("ui/shell/EditorShell.kt")
        assertTrue(shell.contains("\"Поворот родителя\""))
        assertTrue(shell.contains("\"Частичное\""))
    }

    // ---------------------------------------------------------------- 4. кадры: выделение протяжкой, связь дублей

    private val cells = listOf(FrameCell(0, "assets/a.png", 2), FrameCell(2, "assets/b.png", 2), FrameCell(4, "assets/c.png", 3), FrameCell(7, "assets/d.png", 2))

    @Test
    fun rangePickCoversDrawingsUnderTheDrag() {
        assertEquals(setOf(2, 4), FramePick.range(cells, 3, 5))
        assertEquals(setOf(0, 2, 4), FramePick.range(cells, 5, 1))                  // в обратную сторону
        assertEquals(setOf(0, 7), FramePick.range(cells, 8, 8, setOf(0)))          // к прежнему выделению
        assertEquals(setOf(2, 4, 7), FramePick.range(cells, 2, 20))
        assertTrue(FrameGroup.isGroup(FramePick.range(cells, 3, 5), cells))
    }

    @Test
    fun linkedDuplicateSharesTheDrawingUnlinkedCopiesIt() {
        assertFalse(FrameDupLink.DEFAULT)
        assertEquals("assets/b.png", FrameDupLink.file("assets/b.png", "n.png", linked = true))
        assertEquals("assets/n.png", FrameDupLink.file("assets/b.png", "n.png", linked = false))
        val linked = FrameRipple.insertAfter(cells, 2, "assets/b.png", 2, 9, 100)!!
        assertEquals(2, linked.cells.count { it.file == "assets/b.png" })
        assertEquals(1, FrameDupLink.linkedWith(linked.cells, 2).size)
        val copy = FrameRipple.insertAfter(cells, 2, "assets/n.png", 2, 9, 100)!!
        assertTrue(FrameDupLink.linkedWith(copy.cells, 2).isEmpty())
        // группа: связанная копия - те же файлы, отдельная - новые
        val g = FrameGroup.duplicate(cells, setOf(2, 4), listOf("assets/b.png", "assets/c.png"), 9, 100)!!
        assertEquals(2, g.edit.cells.count { it.file == "assets/c.png" })
        val e = FrameClipboard.take(cells, setOf(0), 9)
        assertEquals(listOf("assets/a.png"), FrameClipboard.block(e, e.map { it.file }).map { it.file })
    }

    @Test
    fun frameMenuWiring() {
        val tl = src("ui/timeline/TimelinePanel.kt")
        assertTrue(tl.contains("\"Связывать дубли с исходником\""))
        assertTrue(tl.contains("\"Трансформировать только этот кадр\""))
        assertTrue(tl.contains("vm.pickCellRange(id, from"))
        assertTrue(tl.contains("val sweep = longPress && basePick.isNotEmpty() && from !in basePick"))   // без выделения - перенос, как был
        val vm = src("ui/MainViewModel.kt")
        assertTrue(vm.contains("fun setFrameDupLinked(on: Boolean)"))
        assertTrue(vm.contains("FrameDupLink.PREF"))
        assertTrue(vm.contains("fun transformCurrentFrame()"))
        assertTrue(vm.contains("selectAllPixels()\n        if (sel?.id == m.id) beginSelectionTransform()"))
    }

    // ---------------------------------------------------------------- 4. перо

    @Test
    fun stylusDownAsksForUnbufferedDispatch() {
        for (a in listOf(StylusLatency.ACTION_DOWN, StylusLatency.ACTION_POINTER_DOWN))
            for (t in listOf(StylusLatency.TOOL_TYPE_STYLUS, StylusLatency.TOOL_TYPE_ERASER)) assertTrue(StylusLatency.wantsUnbuffered(a, t))
        assertFalse(StylusLatency.wantsUnbuffered(StylusLatency.ACTION_DOWN, 1))   // палец
        assertFalse(StylusLatency.wantsUnbuffered(StylusLatency.ACTION_DOWN, 3))   // мышь
        assertFalse(StylusLatency.wantsUnbuffered(2, StylusLatency.TOOL_TYPE_STYLUS))   // MOVE
        assertTrue(src("ui/MainScreen.kt").contains("requestUnbufferedDispatch"))
    }

    // ---------------------------------------------------------------- 6. автосетка символа

    @Test
    fun symbolAlphaFollowsFormRectNotWholeCanvas() {
        assertEquals(256 to 128, SymbolMeshAlpha.size(1920, 960))
        // форма 2x2 (одна непрозрачная точка справа снизу) в центральной четверти экземпляра
        val form = byteArrayOf(0, 0, 0, -1)
        val a = SymbolMeshAlpha.embed(form, 2, 2, floatArrayOf(0.25f, 0.25f, 0.5f, 0.5f), 8, 8)!!
        val on = (0 until 64).filter { a[it].toInt() != 0 }.map { it % 8 to it / 8 }
        assertEquals(setOf(4 to 4, 5 to 4, 4 to 5, 5 to 5), on.toSet())
        // нет альфы формы - непрозрачен только прямоугольник формы
        val r = SymbolMeshAlpha.embed(null, 0, 0, floatArrayOf(0.5f, 0f, 0.5f, 0.25f), 4, 4)!!
        assertEquals(2, r.count { it.toInt() != 0 })
        assertNull(SymbolMeshAlpha.embed(ByteArray(4), 2, 2, floatArrayOf(0f, 0f, 1f, 1f), 4, 4))   // прозрачная форма
        val h = SymbolMeshAlpha.withHeader(a, 8, 8)
        val p = SymbolMeshAlpha.parse(h)!!
        assertEquals(8, p.first); assertEquals(8, p.second); assertTrue(p.third contentEquals a)
        // сетка по контуру получается только внутри формы
        val mesh = com.vibetoon.domain.anim.MeshMath.fromContourAuto(400, 400, SymbolMeshAlpha.embed(null, 0, 0, floatArrayOf(0.25f, 0.25f, 0.5f, 0.5f), 64, 64)!!, 64, 64)
        assertNotNull(mesh)
        // контур с небольшим запасом вокруг формы (0.25..0.75), но не весь холст
        for (i in 0 until mesh!!.count) { assertTrue(mesh.u(i) > 0.15f && mesh.u(i) < 0.85f); assertTrue(mesh.v(i) > 0.15f && mesh.v(i) < 0.85f) }
        assertTrue(src("ui/MainViewModel.kt").contains("meshAlpha(l.id, view)"))
    }
}
