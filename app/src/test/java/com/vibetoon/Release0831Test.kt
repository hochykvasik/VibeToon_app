package com.vibetoon

import com.vibetoon.domain.anim.AnimationTrack
import com.vibetoon.domain.anim.Keyframe
import com.vibetoon.domain.anim.Mesh
import com.vibetoon.domain.anim.MeshMath
import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadTarget
import com.vibetoon.domain.anim.ParamFolder
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.PerspectiveMath
import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysOut
import com.vibetoon.domain.anim.Pin
import com.vibetoon.domain.anim.PuppetMath
import com.vibetoon.domain.anim.WarpMath
import com.vibetoon.domain.element.ElementArchive
import com.vibetoon.domain.element.ElementIds
import com.vibetoon.domain.element.ElementInsert
import com.vibetoon.domain.element.ElementListMath
import com.vibetoon.domain.element.ElementManifest
import com.vibetoon.domain.element.ElementSort
import com.vibetoon.domain.element.ElementStats
import com.vibetoon.domain.element.ElementStore
import com.vibetoon.domain.element.MainTabs
import com.vibetoon.domain.model.LayerProps
import com.vibetoon.domain.project.BONE_ID_BASE
import com.vibetoon.domain.project.Bone
import com.vibetoon.domain.project.MEDIA_ID_BASE
import com.vibetoon.domain.project.MediaItem
import com.vibetoon.domain.project.MediaKind
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.project.ProjectJson
import com.vibetoon.domain.project.ProjectMeta
import com.vibetoon.domain.render.LayerTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 0.8.31 (2-й этап): глобальная библиотека «Элементы» и формат .vtelem. Тяжёлый проект (64 слоя, группы с Warp и
 * Perspective, сетки, пины, кости, 2D-контроллеры с папками, физика с «Дыханием», ключи) -> элемент -> .vtelem ->
 * импорт без потерь; повреждённый архив и будущая версия формата; двойная вставка с полной заменой id; исходный проект
 * не меняется; вставка - одна запись Undo/Redo.
 */
class Release0831Test {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private fun kt(path: String) = file("src/main/java/com/vibetoon/$path").readText()

    private fun tmp(name: String): File = File(System.getProperty("java.io.tmpdir"), "vt0831_${name}_${System.nanoTime()}").apply { deleteRecursively(); mkdirs() }

    private val groups = listOf(100_000, 100_001, 100_002, 100_003)
    private fun layer(i: Int) = 100_010 + i
    private val pads = listOf(0, 1, 2)

    /** Тяжёлый проект: 64 картинки в 4 группах, Warp/Perspective на группах, сетки, пины, кости, контроллеры, физика, ключи. */
    private fun heavy(id: String = "heavy01"): ProjectData {
        val media = ArrayList<MediaItem>()
        for ((k, g) in groups.withIndex()) media += MediaItem(g, MediaKind.GROUP, "Группа $k", "")
        val regroup = ArrayList<Pair<Int, Int>>()
        for (i in 0 until 64) {
            media += MediaItem(layer(i), MediaKind.IMAGE, "Слой $i", "assets/l$i.png", 64, 64, i * 10f, i * 5f, 64f, 64f)
            regroup += layer(i) to groups[i % 4]
        }
        val stack = HashMap<Int, List<Int>>()
        stack[-1] = groups
        for ((k, g) in groups.withIndex()) stack[g] = (0 until 64).filter { it % 4 == k }.map { layer(it) }
        val meshes = (0 until 8).associate { layer(it) to Mesh(floatArrayOf(0f, 0f, 64f, 0f, 0f, 64f, 64f, 64f), intArrayOf(0, 1, 2, 1, 3, 2)) }
        val pins = (8 until 12).associate { layer(it) to listOf(Pin(0.2f, 0.3f), Pin(0.8f, 0.7f, stiff = true, chain = 1)) }
        val bones = listOf(Bone(BONE_ID_BASE, "Кость 1", 0f, 0f, 10f, 0f), Bone(BONE_ID_BASE + 1, "Кость 2", 10f, 0f, 20f, 0f))
        val skins = mapOf(layer(0) to mapOf(BONE_ID_BASE to 1f, BONE_ID_BASE + 1 to 0.5f))
        val links = mapOf(BONE_ID_BASE + 1 to BONE_ID_BASE, layer(20) to layer(21))
        val base = HashMap<Int, LayerTransform>()
        val tracks = HashMap<Int, AnimationTrack>()
        for (i in 0 until 24) tracks[layer(i)] = AnimationTrack(layer(i), listOf(Keyframe.of(0, LayerTransform()), Keyframe.of(12, LayerTransform(dx = i.toFloat(), dy = 2f))))
        tracks[WarpMath.pointId(groups[0], 3)] = AnimationTrack(WarpMath.pointId(groups[0], 3), listOf(Keyframe.of(0, LayerTransform()), Keyframe.of(6, LayerTransform(dx = 4f))))
        base[WarpMath.pointId(groups[1], 5)] = LayerTransform(dx = 3f, dy = -2f)
        base[PerspectiveMath.pointId(groups[2], 1)] = LayerTransform(dx = 7f)
        base[MeshMath.vertexId(layer(1), 2)] = LayerTransform(dy = 5f)
        base[PuppetMath.pinId(layer(8), 1)] = LayerTransform(dx = 1f)
        base[layer(5)] = LayerTransform(dx = 9f, scaleX = 1.5f)
        val props = HashMap<Int, LayerProps>()
        props[layer(30)] = LayerProps(opacity = 0.5f, blend = "scrn", mask = layer(31))
        props[layer(32)] = LayerProps(visible = false, clip = true)
        val padList = pads.map { p ->
            val targets = listOf(
                PadTarget(layer(p), 4, listOf(FloatArray(8) { it.toFloat() }, null, null, null, null, null, null, null, null)),
                PadTarget(layer(40 + p), xforms = listOf(floatArrayOf(1f, 2f, 0f, 0f, 0.1f), null, null, null, null, null, null, null, null))
            )
            ParamPad(p, "Контроллер $p", targets, PadAxis("X", 2).withKey(5, 0.75f), PadAxis("Y", 2), folder = if (p < 2) p else -1)
        }
        val folders = listOf(ParamFolder(0, "Лицо", 0xFF8E24AA.toInt()), ParamFolder(1, "Тело", 0))
        val physics = listOf(
            PhysGroup(1, "Волосы", pads[0], outs = listOf(PhysOut(pads[1], 0, 0), PhysOut(pads[2], 1, 1)), breath = 0.5f, breathRate = 0.8f),
            PhysGroup(2, "Хвост", pads[1], outs = listOf(PhysOut(pads[2], 0, 1)))
        )
        return ProjectData(
            ProjectMeta(id, "Герой", 1000, 800, durationFrames = 96, createdAt = 1, updatedAt = 1),
            base = base, tracks = tracks, media = media, regroup = regroup, links = links, bones = bones,
            warps = setOf(groups[0], groups[1]), persps = setOf(groups[2]), meshes = meshes, pins = pins, skins = skins,
            layerProps = props, stackOrder = stack, paramPads = padList, paramFolders = folders, padPhysics = physics
        )
    }

    /** Проект на диске: project.json и текстуры (разные байты, чтобы проверка размеров была честной). */
    private fun writeProject(dir: File, d: ProjectData) {
        dir.mkdirs()
        File(dir, "project.json").writeText(ProjectJson.encode(d))
        File(dir, "assets").mkdirs()
        for (m in d.media) if (m.file.isNotEmpty()) File(dir, m.file).writeBytes(ByteArray(100 + m.id % 97) { (it * 31 + m.id).toByte() })
        File(dir, "thumbnail.png").writeBytes(byteArrayOf(1, 2, 3))
    }

    private fun digest(dir: File): Map<String, String> = dir.walkTopDown().filter { it.isFile }.associate { f ->
        f.relativeTo(dir).invariantSeparatorsPath to MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
    }

    private fun canon(d: ProjectData): String = ProjectJson.encode(d.copy(meta = d.meta.copy(id = "x", name = "x", createdAt = 0, updatedAt = 0, folder = "")))

    private fun export(store: ElementStore, id: String): ByteArray = ByteArrayOutputStream().also { store.export(id, "0.8.31", it) }.toByteArray()

    // ---------------------------------------------------------------- проект -> элемент -> .vtelem -> импорт

    @Test
    fun heavyProjectSurvivesElementAndVtelemRoundTrip() {
        val root = tmp("rt")
        val proj = File(root, "projects/heavy01")
        val src = heavy()
        writeProject(proj, src)
        val reference = ProjectJson.decode(ProjectJson.encode(src)).getOrThrow()
        val store = ElementStore(File(root, "elements"))
        val made = store.fromProject(proj, ElementIds.newId("a1b2c3d4"), "Герой", 5L)
        assertTrue("integrity: ${made.integrity}", made.integrity.ok)
        val s = made.actual
        assertEquals(64, s.layers); assertEquals(4, s.groups); assertEquals(8, s.meshes); assertEquals(2, s.warps); assertEquals(1, s.persps)
        assertEquals(8, s.pins); assertEquals(2, s.bones); assertEquals(3, s.controllers); assertEquals(2, s.folders); assertEquals(2, s.physics)
        assertEquals(64, s.textures)
        assertEquals(made.expected, made.actual)
        assertEquals(canon(reference), canon(store.load(made.meta.id)!!))

        val bytes = export(store, made.meta.id)
        val zip = File(root, "hero.vtelem").apply { writeBytes(bytes) }
        // манифест - первая запись архива, превью рядом
        val first = java.util.zip.ZipInputStream(zip.inputStream()).use { it.nextEntry!!.name }
        assertEquals(ElementArchive.MANIFEST, first)
        val manifest = ElementArchive.readManifest(zip)
        assertEquals(ElementArchive.FORMAT_VERSION, manifest.formatVersion)
        assertEquals("Герой", manifest.name); assertEquals(1000, manifest.canvasW); assertEquals(800, manifest.canvasH)
        assertEquals(s, manifest.stats)

        val other = ElementStore(File(root, "elements2"))
        val imp = other.import(zip, ElementIds.newId("e5f6a7b8"), 9L)
        assertTrue("integrity: ${imp.integrity}", imp.integrity.ok)
        assertEquals(s, imp.stats)
        val back = other.load(imp.meta.id)!!
        assertEquals(canon(reference), canon(back))
        // текстуры байт в байт
        for (m in src.media) if (m.file.isNotEmpty()) assertTrue(File(proj, m.file).readBytes().contentEquals(File(other.dir(imp.meta.id), m.file).readBytes()))
        assertTrue(File(other.dir(imp.meta.id), "thumbnail.png").isFile)
        root.deleteRecursively()
    }

    @Test
    fun makeElementNeverTouchesOriginalProject() {
        val root = tmp("orig")
        val proj = File(root, "projects/heavy01")
        writeProject(proj, heavy())
        val before = digest(proj)
        val stamps = proj.walkTopDown().filter { it.isFile }.associate { it.path to it.lastModified() }
        val store = ElementStore(File(root, "elements"))
        store.fromProject(proj, ElementIds.newId("11111111"), "Герой", 5L)
        store.fromProject(proj, ElementIds.newId("22222222"), "Герой", 6L)
        assertEquals(before, digest(proj))
        assertEquals(stamps, proj.walkTopDown().filter { it.isFile }.associate { it.path to it.lastModified() })
        // второй элемент - отдельная копия с другим именем
        val names = store.list().map { it.meta.name }.sorted()
        assertEquals(2, names.size); assertNotEquals(names[0], names[1])
        assertFalse(File(root, "elements").listFiles()!!.any { it.name.startsWith(".") })
        root.deleteRecursively()
    }

    @Test
    fun integrityMismatchIsReportedNotHidden() {
        val root = tmp("miss")
        val proj = File(root, "projects/p")
        writeProject(proj, heavy())
        val store = ElementStore(File(root, "elements"))
        val made = store.fromProject(proj, ElementIds.newId("33333333"), "Герой", 5L)
        val expectedWithFake = made.expected.copy(layers = made.expected.layers + 1)
        val integrity = com.vibetoon.domain.element.Integrity.compare(expectedWithFake, made.actual, listOf("assets/l1.png"))
        assertFalse(integrity.ok)
        assertEquals(1, integrity.mismatches.size)
        assertEquals("Слои", integrity.mismatches[0].field)
        assertEquals(listOf("assets/l1.png"), integrity.missingTextures)
        root.deleteRecursively()
    }

    // ---------------------------------------------------------------- повреждённый архив, будущая версия, нет текстур

    @Test
    fun corruptArchiveIsRejectedWithoutPartialElement() {
        val root = tmp("bad")
        val proj = File(root, "p")
        writeProject(proj, heavy())
        val store = ElementStore(File(root, "elements"))
        val made = store.fromProject(proj, ElementIds.newId("44444444"), "Герой", 5L)
        val bytes = export(store, made.meta.id)
        val target = ElementStore(File(root, "lib"))
        for (cut in listOf(10, bytes.size / 3, bytes.size - 30)) {
            val zip = File(root, "cut$cut.vtelem").apply { writeBytes(bytes.copyOf(cut)) }
            try {
                target.import(zip, ElementIds.newId("5555555$cut".take(8)), 1L)
                fail("truncated archive accepted: $cut")
            } catch (e: ElementArchive.ElementException) {
                assertTrue(e.reason in setOf(ElementArchive.Reason.DAMAGED, ElementArchive.Reason.MISSING_TEXTURES, ElementArchive.Reason.READ_FAILED))
            }
            assertTrue(target.list().isEmpty())
            assertTrue(File(root, "lib").listFiles().orEmpty().isEmpty())
        }
        val junk = File(root, "junk.vtelem").apply { writeBytes(ByteArray(4096) { it.toByte() }) }
        try { target.import(junk, ElementIds.newId("66666666"), 1L); fail("junk accepted") } catch (e: ElementArchive.ElementException) { }
        assertTrue(target.list().isEmpty())
        root.deleteRecursively()
    }

    private fun zipOf(file: File, entries: List<Pair<String, ByteArray>>) {
        ZipOutputStream(file.outputStream()).use { z -> for ((n, b) in entries) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }

    @Test
    fun futureFormatVersionGivesClearMessage() {
        val root = tmp("future")
        val m = ElementManifest(ElementArchive.FORMAT_VERSION + 5, "9.9.9", "el_x", "Будущее", 1L, ElementStats(), 100, 100, ProjectJson.VERSION)
        val zip = File(root, "future.vtelem")
        zipOf(zip, listOf(ElementArchive.MANIFEST to m.encode().toByteArray(), "project.json" to ProjectJson.encode(heavy()).toByteArray()))
        val store = ElementStore(File(root, "lib"))
        try { store.import(zip, ElementIds.newId("77777777"), 1L); fail("future version accepted") }
        catch (e: ElementArchive.ElementException) { assertEquals(ElementArchive.Reason.NEWER_VERSION, e.reason) }
        assertTrue(store.list().isEmpty())
        assertTrue(ElementArchive.Reason.NEWER_VERSION.message.contains("новой версии"))
        root.deleteRecursively()
    }

    @Test
    fun foreignArchiveAndOldManifestDefaults() {
        val root = tmp("foreign")
        val zip = File(root, "x.vtelem")
        zipOf(zip, listOf(ElementArchive.MANIFEST to "{\"kind\":\"something-else\"}".toByteArray()))
        try { ElementArchive.readManifest(zip); fail() } catch (e: ElementArchive.ElementException) { assertEquals(ElementArchive.Reason.NOT_ELEMENT, e.reason) }
        // старый / неполный манифест - безопасные значения
        val old = ElementManifest.decode("{\"name\":\"Старый\"}")
        assertEquals(1, old.formatVersion); assertEquals("Старый", old.name); assertEquals(ElementStats(), old.stats); assertEquals(0, old.canvasW)
        // архив без манифеста - не элемент
        val noManifest = File(root, "y.vtelem")
        zipOf(noManifest, listOf("project.json" to "{}".toByteArray()))
        try { ElementStore(File(root, "lib")).import(noManifest, ElementIds.newId("88888888"), 1L); fail() } catch (e: ElementArchive.ElementException) { }
        root.deleteRecursively()
    }

    @Test
    fun missingTexturesAbortImportCompletely() {
        val root = tmp("tex")
        val proj = File(root, "p")
        writeProject(proj, heavy())
        val store = ElementStore(File(root, "elements"))
        val made = store.fromProject(proj, ElementIds.newId("99999999"), "Герой", 5L)
        File(store.dir(made.meta.id), "assets/l7.png").delete()
        val zip = File(root, "m.vtelem").apply { writeBytes(export(store, made.meta.id)) }
        val lib = ElementStore(File(root, "lib"))
        try { lib.import(zip, ElementIds.newId("aaaaaaaa"), 1L); fail("missing texture accepted") }
        catch (e: ElementArchive.ElementException) {
            assertEquals(ElementArchive.Reason.MISSING_TEXTURES, e.reason)
            assertTrue(e.detail.any { it.endsWith("l7.png") })
        }
        assertTrue(lib.list().isEmpty())
        assertTrue(File(root, "lib").listFiles().orEmpty().isEmpty())
        root.deleteRecursively()
    }

    // ---------------------------------------------------------------- вставка: двойная, без конфликтов id, одна запись Undo

    private fun target(): ProjectData {
        val own = listOf(
            MediaItem(100_000, MediaKind.IMAGE, "Фон", "assets/bg.png", 10, 10, 0f, 0f, 10f, 10f),
            MediaItem(100_001, MediaKind.GROUP, "Герой", "")
        )
        return ProjectData(ProjectMeta("dst", "Сцена", 1000, 800, durationFrames = 120), media = own,
            bones = listOf(Bone(BONE_ID_BASE, "Своя", 0f, 0f, 1f, 1f)),
            paramPads = listOf(ParamPad(0, "Свой", listOf(PadTarget(100_000)), PadAxis("X", 2), PadAxis("Y", 0))),
            paramFolders = listOf(ParamFolder(0, "Своя папка")),
            padPhysics = listOf(PhysGroup(1, "Своя физика", 0)),
            stackOrder = mapOf(-1 to listOf(100_000, 100_001)))
    }

    private fun insert(dst: ProjectData, src: ProjectData): Pair<ProjectData, ElementInsert.Plan> {
        val first = (dst.media.maxOf { it.id }) + 1
        val plan = ElementInsert.plan(src, null, ElementInsert.Target(dst, first, emptySet()), src.meta.name)
        return ElementInsert.merge(dst, plan) to plan
    }

    @Test
    fun doubleInsertRemapsEveryIdWithoutConflicts() {
        val src = ProjectJson.decode(ProjectJson.encode(heavy())).getOrThrow()
        val dst0 = target()
        val (dst1, p1) = insert(dst0, src)
        val (dst2, p2) = insert(dst1, src)

        // уникальность всех id
        assertEquals(dst2.media.size, dst2.media.map { it.id }.toSet().size)
        assertEquals(dst2.bones.size, dst2.bones.map { it.id }.toSet().size)
        assertEquals(dst2.paramPads.size, dst2.paramPads.map { it.id }.toSet().size)
        assertEquals(dst2.paramFolders.size, dst2.paramFolders.map { it.id }.toSet().size)
        assertEquals(dst2.padPhysics.size, dst2.padPhysics.map { it.id }.toSet().size)
        assertEquals(2 + 2 * (1 + 4 + 64), dst2.media.size)
        assertEquals(1 + 2 * 2, dst2.bones.size)
        assertEquals(1 + 2 * 3, dst2.paramPads.size)
        assertEquals(1 + 2 * 2, dst2.padPhysics.size)
        assertTrue(dst2.media.all { it.id in MEDIA_ID_BASE until BONE_ID_BASE })

        // корневые группы: имя элемента, при повторе - с номером (своя группа «Герой» уже есть)
        assertEquals("Герой (2)", p1.rootName)
        assertEquals("Герой (3)", p2.rootName)
        assertEquals(listOf(100_000, 100_001, p1.rootId, p2.rootId), dst2.stackOrder[-1])

        for (p in listOf(p1, p2)) {
            val ids = p.idMap
            // вставленные узлы - только новые id, ни одного старого
            assertTrue(ids.values.none { it in src.media.map { m -> m.id } && it in dst0.media.map { m -> m.id } })
            // группы: Warp/Perspective/порядок детей
            assertEquals(groups.map { ids.getValue(it) }.toSet(), p.fragment.media.filter { it.kind == MediaKind.GROUP && it.id != p.rootId }.map { it.id }.toSet())
            assertEquals(setOf(ids.getValue(groups[0]), ids.getValue(groups[1])), p.fragment.warps)
            assertEquals(setOf(ids.getValue(groups[2])), p.fragment.persps)
            assertEquals(groups.map { ids.getValue(it) }, p.fragment.stackOrder[p.rootId])
            assertEquals((0 until 64).filter { it % 4 == 1 }.map { ids.getValue(layer(it)) }, p.fragment.stackOrder[ids.getValue(groups[1])])
            // производные id дорожек и base переведены на новые слои
            assertTrue(p.fragment.tracks.containsKey(WarpMath.pointId(ids.getValue(groups[0]), 3)))
            assertEquals(3f, p.fragment.base.getValue(WarpMath.pointId(ids.getValue(groups[1]), 5)).dx, 0f)
            assertEquals(7f, p.fragment.base.getValue(PerspectiveMath.pointId(ids.getValue(groups[2]), 1)).dx, 0f)
            assertEquals(5f, p.fragment.base.getValue(MeshMath.vertexId(ids.getValue(layer(1)), 2)).dy, 0f)
            assertEquals(1f, p.fragment.base.getValue(PuppetMath.pinId(ids.getValue(layer(8)), 1)).dx, 0f)
            for (i in 0 until 24) assertEquals(2, p.fragment.tracks.getValue(ids.getValue(layer(i))).keys.size)
            assertTrue(p.fragment.tracks.values.all { it.layerId in p.fragment.tracks.keys })
            // сетки, пины, кости, скининг, привязки
            assertEquals((0 until 8).map { ids.getValue(layer(it)) }.toSet(), p.fragment.meshes.keys)
            assertEquals((8 until 12).map { ids.getValue(layer(it)) }.toSet(), p.fragment.pins.keys)
            val boneIds = p.fragment.bones.map { it.id }
            assertEquals(mapOf(ids.getValue(BONE_ID_BASE) to 1f, ids.getValue(BONE_ID_BASE + 1) to 0.5f), p.fragment.skins.getValue(ids.getValue(layer(0))))
            assertEquals(ids.getValue(BONE_ID_BASE), p.fragment.links.getValue(ids.getValue(BONE_ID_BASE + 1)))
            assertEquals(ids.getValue(layer(21)), p.fragment.links.getValue(ids.getValue(layer(20))))
            assertTrue(boneIds.all { it >= BONE_ID_BASE })
            // маска и свойства
            assertEquals(ids.getValue(layer(31)), p.fragment.layerProps.getValue(ids.getValue(layer(30))).mask)
            assertEquals("scrn", p.fragment.layerProps.getValue(ids.getValue(layer(30))).blend)
            assertFalse(p.fragment.layerProps.getValue(ids.getValue(layer(32))).visible)
            // контроллеры: цели на новых слоях, папки и физика на новых id
            for (pad in p.fragment.paramPads) {
                assertTrue(pad.targets.all { t -> t.layer in p.fragment.media.map { it.id } })
                assertTrue(pad.folder == -1 || pad.folder in p.folderMap.values)
            }
            assertEquals(src.paramPads.map { it.x.keys.size }, p.fragment.paramPads.map { it.x.keys.size })
            for (g in p.fragment.padPhysics) {
                assertTrue(g.input in p.padMap.values)
                assertTrue(g.outs.all { it.pad in p.padMap.values })
            }
            assertEquals(0.5f, p.fragment.padPhysics.first { it.name == "Волосы" }.breath, 0f)
        }
        // два вставленных экземпляра не делят ни одного id
        assertTrue(p1.idMap.values.toSet().intersect(p2.idMap.values.toSet()).isEmpty())
        assertTrue(p1.padMap.values.toSet().intersect(p2.padMap.values.toSet()).isEmpty())
        assertTrue(p1.physMap.values.toSet().intersect(p2.physMap.values.toSet()).isEmpty())
        // проект сохраняется и читается
        val back = ProjectJson.decode(ProjectJson.encode(dst2)).getOrThrow()
        assertEquals(dst2.media.size, back.media.size)
        assertEquals(dst2.paramPads.size, back.paramPads.size)
    }

    @Test
    fun insertIsOneUndoStepAndLeavesOriginalStateIntact() {
        val src = ProjectJson.decode(ProjectJson.encode(heavy())).getOrThrow()
        val dst = target()
        val before = ProjectJson.encode(dst)
        val (merged, plan) = insert(dst, src)
        // слияние не трогает исходные данные (снимок Undo = состояние до вставки)
        assertEquals(before, ProjectJson.encode(dst))
        // Undo: убрать всё вставленное - ровно прежний проект; Redo - снова тот же итог
        val ids = plan.fragment.media.map { it.id }.toSet()
        assertEquals(dst.media, merged.media.filter { it.id !in ids })
        assertEquals(dst.paramPads.map { it.id }, merged.paramPads.map { it.id }.filter { it !in plan.padMap.values })
        assertEquals(ProjectJson.encode(merged), ProjectJson.encode(ElementInsert.merge(dst, plan)))
        // в редакторе вставка - одна запись истории и одно восстановление снимка
        val vm = kt("ui/MainViewModel.kt")
        val body = vm.substring(vm.indexOf("fun insertElement(elementId: String)"), vm.indexOf("fun exportElementFile("))
        assertEquals(1, Regex("checkpoint\\(\"add\", force = true\\)").findAll(body).count())
        assertEquals(1, Regex("restore\\(Snapshot\\(").findAll(body).count())
        assertTrue(body.indexOf("checkpoint(\"add\", force = true)") < body.indexOf("restore(Snapshot("))
        // неудача - записанные файлы удаляются, проект не меняется
        assertTrue(body.contains("if (!inserted)") && body.contains("f.delete()"))
    }

    @Test
    fun limitsAreCheckedBeforeAnyChange() {
        val src = ProjectJson.decode(ProjectJson.encode(heavy())).getOrThrow()
        val many = target().copy(paramPads = (0 until 31).map { ParamPad(it, "P$it", emptyList(), PadAxis("X", 2), PadAxis("Y", 0)) })
        try { insert(many, src); fail("pad limit not checked") } catch (e: ElementInsert.LimitException) { assertEquals(ElementInsert.Limit.PADS, e.limit) }
        val phys = target().copy(padPhysics = (1..49).map { PhysGroup(it, "G$it", 0) })   // 0.8.32: предел 50
        try { insert(phys, src); fail("physics limit not checked") } catch (e: ElementInsert.LimitException) { assertEquals(ElementInsert.Limit.PHYSICS, e.limit) }
    }

    @Test
    fun psdLayersOfElementBecomeImagesInCanvasSpace() {
        // элемент с PSD-источником: у проекта свой PSD, поэтому слои PSD элемента вставляются картинками
        val psd = listOf(
            com.vibetoon.nativebridge.LayerInfo(0, "Тело", 10, 20, 100, 50, 0.8f, true, 0, 2, "norm", false),
            com.vibetoon.nativebridge.LayerInfo(1, "Пусто", 0, 0, 0, 0, 1f, true, 0, 2, "norm", false),
            com.vibetoon.nativebridge.LayerInfo(2, "Группа", 0, 0, 0, 0, 1f, true, 1, -1, "pass", false),
            com.vibetoon.nativebridge.LayerInfo(3, "Удалённый", 0, 0, 30, 30, 1f, true, 0, -1, "norm", false)
        )
        val src = ProjectData(ProjectMeta("e", "Сборка", 400, 400), psd = com.vibetoon.domain.project.PsdRef("assets/source.psd", "a.psd", 200, 200),
            deleted = setOf(3), base = mapOf(0 to LayerTransform(dx = 10f)),
            tracks = mapOf(0 to AnimationTrack(0, listOf(Keyframe.of(0, LayerTransform()), Keyframe.of(5, LayerTransform(dx = 4f))))))
        val fit = com.vibetoon.domain.project.ProjectMath.fit(200, 200, 400, 400)   // масштаб 2
        val plan = ElementInsert.plan(src, ElementInsert.PsdPart(psd, fit), ElementInsert.Target(target(), 100_002, emptySet()), "Сборка")
        assertEquals(1, plan.bakes.size)
        val body = plan.fragment.media.first { it.name == "Тело" }
        assertEquals(MediaKind.IMAGE, body.kind)
        assertEquals(20f, body.x, 0.01f); assertEquals(40f, body.y, 0.01f); assertEquals(200f, body.w, 0.01f); assertEquals(100f, body.h, 0.01f)
        assertEquals(plan.bakes[0].to, body.file)
        assertEquals(MediaKind.GROUP, plan.fragment.media.first { it.name == "Группа" }.kind)
        assertTrue(plan.fragment.media.none { it.name == "Удалённый" || it.name == "Пусто" })
        // сдвиги PSD-слоя в пикселях холста (x2)
        assertEquals(20f, plan.fragment.base.getValue(body.id).dx, 0.01f)
        assertEquals(8f, plan.fragment.tracks.getValue(body.id).keys[1].dx, 0.01f)
        assertEquals(0.8f, plan.fragment.layerProps.getValue(body.id).opacity, 0.001f)
        assertTrue(plan.fragment.media.all { it.id >= MEDIA_ID_BASE })
    }

    @Test
    fun differentCanvasCentersElement() {
        val src = ProjectJson.decode(ProjectJson.encode(heavy())).getOrThrow()
        val dst = target().copy(meta = target().meta.copy(width = 2000, height = 1000))
        val (_, plan) = insert(dst, src)
        val t = plan.fragment.base.getValue(plan.rootId)
        assertEquals(500f, t.dx, 0f); assertEquals(100f, t.dy, 0f)
    }

    // ---------------------------------------------------------------- библиотека: список, поиск, сортировка, ids

    @Test
    fun libraryListRenameDuplicateDelete() {
        val root = tmp("lib")
        val store = ElementStore(File(root, "elements"))
        val a = store.create(ProjectMeta(ElementIds.newId("00000001"), "Кот", 500, 500, createdAt = 1, updatedAt = 1))
        val b = store.create(ProjectMeta(ElementIds.newId("00000002"), "Аист", 500, 500, createdAt = 2, updatedAt = 2))
        assertTrue(ElementIds.isElement(a.id)); assertFalse(ElementIds.isElement("abcd1234"))
        assertEquals(2, store.list().size)
        assertEquals("Пёс", store.rename(a.id, "  Пёс ")!!.name)
        val dup = store.duplicate(b.id, ElementIds.newId("00000003"), "(копия)")!!
        assertEquals("Аист (копия)", dup.name)
        assertEquals(3, store.list().size)
        store.delete(dup.id)
        assertEquals(2, store.list().size)
        val list = store.list()
        assertEquals(listOf("Аист", "Пёс"), ElementListMath.visible(list, "", ElementSort.NAME, { it.meta }, { it.bytes }).map { it.meta.name })
        assertEquals(listOf("Пёс"), ElementListMath.visible(list, "пё", ElementSort.DATE, { it.meta }, { it.bytes }).map { it.meta.name })
        assertEquals("Пёс (Элемент)", ElementListMath.title("Пёс", "Элемент"))
        assertEquals(MainTabs.PROJECTS, MainTabs.of(7)); assertEquals(MainTabs.ELEMENTS, MainTabs.of(1))
        assertTrue(ElementArchive.fileName("a/b:c").endsWith(".vtelem")); assertFalse(ElementArchive.fileName("a/b").contains("/"))
        root.deleteRecursively()
    }

    // ---------------------------------------------------------------- подключение: интерфейс, intent, переводы

    @Test
    fun wiringUiIntentAndTranslations() {
        val manifest = file("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.intent.action.VIEW") && manifest.contains("vtelem"))
        val act = kt("MainActivity.kt")
        assertTrue(act.contains("handleElementIntent(intent)") && act.contains("app.importElement(uri)"))
        val projects = kt("ui/projects/ProjectsScreen.kt")
        assertTrue(projects.contains("Text(\"Сделать элементом\")") && projects.contains("app.makeElement(p.id)") && projects.contains("MainTabRow("))
        val pane = kt("ui/projects/ElementsScreen.kt")
        for (s in listOf("\"Импорт (.vtelem)\"", "\"Редактировать\"", "\"Вставить в проект\"", "\"Экспорт (.vtelem)\"", "\"Поделиться (.vtelem)\"", "\"Переименовать\"", "\"Дублировать\"", "\"Удалить\""))
            assertTrue(s, pane.contains(s))
        val shell = kt("ui/shell/EditorShell.kt")
        assertTrue(shell.contains("ElementListMath.title(projectTitle, elementWord)") && shell.contains("vm.insertElement(e.meta.id)"))
        val export = kt("ui/ExportDialog.kt")
        assertTrue(export.contains("ELEMENT(\"Элемент (.vtelem)\""))
        assertTrue(file("src/main/res/xml/file_paths.xml").readText().contains("elements_share/"))
        val en = file("src/main/res/values-en/strings.xml").readText()
        val zh = file("src/main/res/values-zh-rCN/strings.xml").readText()
        val ja = file("src/main/res/values-ja/strings.xml").readText()
        assertTrue(en.contains(">Element<") && zh.contains(">元件<") && ja.contains(">エレメント<"))
        assertTrue(en.contains(">Make element<") && zh.contains(">转为元件<") && ja.contains(">エレメントにする<"))
        // тексты интерфейса - без упоминания сторонних программ
        for (src in listOf(pane, export.substring(export.indexOf("ELEMENT(")).take(2000))) assertFalse(src.contains("Live2D") || src.contains("Alight"))
    }
}
