package com.vibetoon.domain.element

import com.vibetoon.domain.anim.AnimationTrack
import com.vibetoon.domain.anim.EffectTracks
import com.vibetoon.domain.anim.MeshMath
import com.vibetoon.domain.anim.PadDef
import com.vibetoon.domain.anim.PadXf
import com.vibetoon.domain.anim.ParamFolder
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.PathLayerMath
import com.vibetoon.domain.anim.PerspectiveMath
import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PuppetMath
import com.vibetoon.domain.anim.TextFxTracks
import com.vibetoon.domain.anim.TrackGroups
import com.vibetoon.domain.anim.TurbMath
import com.vibetoon.domain.anim.WarpMath
import com.vibetoon.domain.model.Affine2D
import com.vibetoon.domain.model.LayerProps
import com.vibetoon.domain.model.StackOrder
import com.vibetoon.domain.project.BONE_ID_BASE
import com.vibetoon.domain.project.Bone
import com.vibetoon.domain.project.Clip
import com.vibetoon.domain.project.GroupDeformationAnchor
import com.vibetoon.domain.project.MEDIA_ID_BASE
import com.vibetoon.domain.project.MediaItem
import com.vibetoon.domain.project.MediaKind
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.render.LayerTransform
import com.vibetoon.nativebridge.LayerInfo
import com.vibetoon.nativebridge.LayerKind
import kotlin.math.roundToInt

/**
 * Вставка элемента из глобальной библиотеки в проект. Чистая часть: план вставки и слияние с данными проекта.
 *
 * Элемент - полный проект (.tsproj-модель). При вставке каждый узел получает новый id: слои и группы (медиа-диапазон),
 * кости, 2D-контроллеры, их папки и группы физики. Все ссылки (родители, порядок в группах, маски, пути, символы,
 * скининг, привязки, сетки, пины, Warp/Perspective, дорожки ключей и их производные id, контроллеры и физика)
 * переводятся по одной таблице «старый id -> новый id». Вставленное содержимое кладётся в корневую группу с именем
 * элемента («Имя (2)» при повторе). Слои PSD-источника элемента становятся картинками (их пиксели пишет вызывающий код
 * по [Plan.bakes]): у проекта один PSD-источник, поэтому PSD элемента в проект не переносится; положение слоёв, сдвиги
 * ключей, пивоты и сдвиги трансформаций контроллеров пересчитываются из координат PSD в координаты холста.
 *
 * Слияние ([merge]) делается одним шагом, поэтому в редакторе вся вставка - одна запись Undo/Redo. Если план не
 * строится (превышен предел контроллеров или групп физики), проект не меняется.
 */
object ElementInsert {
    /** Слои PSD-источника элемента и вписывание PSD в холст элемента. */
    class PsdPart(val layers: List<LayerInfo>, val fit: Affine2D)

    /** Что занято в проекте: текущие данные, первый свободный id слоя и имена файлов в assets. */
    class Target(val data: ProjectData, val firstMediaId: Int, val assetNames: Set<String>)

    /** Копия файла элемента ([from] - путь в папке элемента) в проект ([to] - путь в папке проекта). */
    data class FileCopy(val from: String, val to: String, val required: Boolean)

    /** Слой PSD элемента -> картинка [to] нового слоя [mediaId] (пиксели слоя PSD в его размере). */
    data class Bake(val psdId: Int, val mediaId: Int, val to: String, val w: Int, val h: Int)

    enum class Limit(val message: String) {
        MEDIA("В проекте не хватает места для новых слоёв"),
        PADS("Слишком много 2D-контроллеров: элемент не поместится в проект (предел 32)"),
        FOLDERS("Слишком много папок 2D-контроллеров: элемент не поместится в проект (предел 32)"),
        PHYSICS("Слишком много групп физики: элемент не поместится в проект (предел 50)")
    }

    class LimitException(val limit: Limit) : IllegalStateException(limit.message)

    class Plan(
        val rootId: Int,
        val rootName: String,
        /** Новые данные (meta - из проекта): слои, ключи, кости, контроллеры... только вставляемое. */
        val fragment: ProjectData,
        val files: List<FileCopy>,
        val bakes: List<Bake>,
        /** Старый id узла (PSD, слой, кость) -> новый. */
        val idMap: Map<Int, Int>,
        val padMap: Map<Int, Int>,
        val folderMap: Map<Int, Int>,
        val physMap: Map<Int, Int>,
        /**
         * 0.8.33: пропущено слоёв, которые в элементе видны (в дереве слоёв редактора), но не перенесены. Раньше сюда
         * попадали камера элемента (у проекта своя), пустые слои PSD без пикселей и узлы вне дерева (их в элементе не видно
         * ни на холсте, ни в списке слоёв) - сообщение «Пропущено слоёв: 1» появлялось без потери содержимого.
         */
        val skipped: Int,
        /** 0.8.33: имена пропущенных видимых слоёв (для сообщения). */
        val skippedNames: List<String> = emptyList(),
        /** 0.8.33: не перенесено невидимого в элементе: камера, пустые слои PSD, узлы вне дерева (не потеря). */
        val notDrawn: Int = 0
    ) {
        /** Новые id слоёв (с корневой группой), по возрастанию. */
        val mediaIds: List<Int> get() = fragment.media.map { it.id }.sorted()
    }

    // ------------------------------------------------------------------ производные id дорожек

    /**
     * Новый id дорожки / записи base для узла-владельца, переведённого [map]: сам узел, точки Warp, вершины Mesh, углы
     * Perspective, параметры Turbulent, пины, положение на пути, параметры текста, эффекты (отрицательные id), незаписанные
     * трансформации и деформации контроллеров. null - владелец не переносится или id служебный (кэш отрисовки).
     */
    fun remapTrackId(id: Int, map: (Int) -> Int?): Int? {
        if (id < 0) {
            val v = -1L - id
            val per = (EffectTracks.SLOTS * EffectTracks.PARAMS).toLong()
            val layer = (v / per).toInt()
            val rest = (v % per).toInt()
            val n = map(layer) ?: return null
            if (n > EffectTracks.MAX_LAYER) return null
            return -1 - (n * EffectTracks.SLOTS * EffectTracks.PARAMS + rest)
        }
        return when {
            id < GHOST_FLOOR -> map(id)
            id < WarpMath.ID_BASE -> null   // призраки кальки и отголоски - только отрисовка
            id < MeshMath.ID_BASE -> sub(id, WarpMath.ID_BASE, WarpMath.POINTS, map)
            id < PerspectiveMath.ID_BASE -> sub(id, MeshMath.ID_BASE, MeshMath.MAX_VERTS, map)
            id < TurbMath.ID_BASE -> sub(id, PerspectiveMath.ID_BASE, PerspectiveMath.CORNERS, map)
            id < PuppetMath.ID_BASE -> sub(id, TurbMath.ID_BASE, TurbMath.PARAMS, map)
            id < PathLayerMath.ID_BASE -> sub(id, PuppetMath.ID_BASE, PuppetMath.MAX_PINS, map)
            PathLayerMath.isProgressId(id) && id < TextFxTracks.ID_BASE -> map(PathLayerMath.layerOf(id))?.let { PathLayerMath.progressId(it) }
            TextFxTracks.isId(id) && id < PadXf.ID_BASE -> sub(id, TextFxTracks.ID_BASE, TextFxTracks.PARAMS, map)
            PadXf.isId(id) -> map(PadXf.layerOf(id))?.let { PadXf.id(it) }
            PadDef.isPendingId(id) -> map(PadDef.layerOf(id))?.let { PadDef.storageId(it, PadDef.slotOf(id)) }
            else -> null
        }
    }

    /** Граница служебных id отрисовки (призраки кальки с 900 000). */
    private const val GHOST_FLOOR = 900_000

    private fun sub(id: Int, base: Int, per: Int, map: (Int) -> Int?): Int? {
        val off = id - base
        val owner = off / per
        val k = off % per
        val n = map(owner) ?: return null
        val out = base.toLong() + n.toLong() * per + k
        return if (out > Int.MAX_VALUE) null else out.toInt()
    }

    // ------------------------------------------------------------------ порядок слоёв элемента

    /**
     * Слои элемента в порядке отрисовки, как их собирает редактор: слои PSD (без удалённых, перенесённые - в своих
     * группах), затем визуальные медиа-слои; явный порядок детей групп применяется поверх.
     */
    fun layersOf(src: ProjectData, psd: List<LayerInfo>?): List<LayerInfo> {
        val parentOf = src.regroup.toMap()
        val mediaInfos = src.media.filter { it.isVisual }.map {
            if (it.kind == MediaKind.GROUP) LayerInfo(it.id, it.name, 0, 0, 0, 0, 1f, true, 1, parentOf[it.id] ?: -1, "norm", false)
            else LayerInfo(it.id, it.label, it.x.roundToInt(), it.y.roundToInt(), it.w.roundToInt().coerceAtLeast(1), it.h.roundToInt().coerceAtLeast(1),
                1f, true, 0, parentOf[it.id] ?: -1, "norm", false)
        }
        val psdVisible = psd.orEmpty().filter { it.id !in src.deleted && it.id < MEDIA_ID_BASE }
        val byId = psdVisible.associateBy { it.id }
        val moved = src.regroup.mapNotNull { (id, p) -> byId[id]?.copy(parentId = p) }
        return StackOrder.apply(psdVisible.filter { it.id !in parentOf } + moved + mediaInfos, src.stackOrder)
    }

    // ------------------------------------------------------------------ план

    fun plan(src: ProjectData, psd: PsdPart?, target: Target, name: String): Plan {
        val dst = target.data
        val layers = layersOf(src, psd?.layers).filter { it.kind != LayerKind.GROUP_END }
        val mediaById = src.media.associateBy { it.id }
        val cameras = src.media.filter { it.kind == MediaKind.CAMERA }.mapTo(HashSet()) { it.id }
        // достижимые от корня узлы (без камеры): дети удалённых групп PSD и камеры не рисуются и не переносятся
        val byParent = layers.filter { it.id !in cameras }.groupBy { it.parentId }
        val order = ArrayList<LayerInfo>()
        val seen = HashSet<Int>()
        fun walk(p: Int) {
            if (!seen.add(p)) return
            for (l in byParent[p].orEmpty()) { order += l; if (l.kind == LayerKind.GROUP_OPEN || l.kind == LayerKind.GROUP_CLOSED) walk(l.id) }
        }
        walk(StackOrder.ROOT)
        val kept = order.distinctBy { it.id }
        val isGroup = kept.associate { it.id to (it.kind == LayerKind.GROUP_OPEN || it.kind == LayerKind.GROUP_CLOSED) }
        // пустые слои PSD (без пикселей) не переносятся
        val nodes = kept.filter { l -> !(l.id < MEDIA_ID_BASE && isGroup[l.id] != true && l.isEmpty) }
        val audio = src.media.filter { !it.isVisual }

        // ---- новые id
        var nextMedia = maxOf(target.firstMediaId, MEDIA_ID_BASE)
        fun allocMedia(): Int { val id = nextMedia++; if (id >= BONE_ID_BASE) throw LimitException(Limit.MEDIA); return id }
        val rootId = allocMedia()
        val idMap = LinkedHashMap<Int, Int>()
        for (l in nodes) idMap[l.id] = allocMedia()
        for (a in audio) idMap[a.id] = allocMedia()
        var nextBone = maxOf(BONE_ID_BASE, (dst.bones.maxOfOrNull { it.id } ?: 0) + 1)
        for (b in src.bones) idMap[b.id] = nextBone++
        val m: (Int) -> Int? = { idMap[it] }
        // 0.8.33: невидимое в элементе (камера, пустые слои PSD, узлы вне дерева) - не потеря и в «Пропущено» не идёт
        val notDrawn = src.media.count { it.isVisual && it.id !in idMap } + (psd?.layers.orEmpty().count { it.kind != LayerKind.GROUP_END && it.id !in src.deleted && it.id < MEDIA_ID_BASE } -
            nodes.count { it.id < MEDIA_ID_BASE && it.id !in mediaById })   // группы VibeToon с id < MEDIA_ID_BASE - медиа, не PSD
        val lostNames = ArrayList<String>()

        if (dst.paramPads.size + src.paramPads.size > ParamPad.MAX_PADS) throw LimitException(Limit.PADS)
        if (dst.paramFolders.size + src.paramFolders.size > ParamPad.MAX_PADS) throw LimitException(Limit.FOLDERS)
        if (dst.padPhysics.size + src.padPhysics.size > PhysMath.MAX_GROUPS) throw LimitException(Limit.PHYSICS)
        val padMap = LinkedHashMap<Int, Int>()
        var nextPad = (dst.paramPads.maxOfOrNull { it.id } ?: -1) + 1
        for (p in src.paramPads) if (p.id !in padMap) padMap[p.id] = nextPad++
        val folderMap = LinkedHashMap<Int, Int>()
        var nextFolder = (dst.paramFolders.maxOfOrNull { it.id } ?: -1) + 1
        for (f in src.paramFolders) if (f.id !in folderMap) folderMap[f.id] = nextFolder++
        val physMap = LinkedHashMap<Int, Int>()
        var nextPhys = (dst.padPhysics.maxOfOrNull { it.id } ?: 0) + 1
        for (g in src.padPhysics) if (g.id !in physMap) physMap[g.id] = nextPhys++

        // ---- PSD -> холст (узлы PSD становятся медиа-слоями в координатах холста)
        val fit = psd?.fit ?: Affine2D.IDENTITY
        val s = fit.a
        // узлы в координатах PSD: слои PSD и группы VibeToon с id < MEDIA_ID_BASE (они тоже живут в координатах PSD - см.
        // SceneDomain), их сдвиги, пивоты и рамки переводятся вписыванием в координаты холста
        val fromPsd: (Int) -> Boolean = { it < MEDIA_ID_BASE }
        fun scaled(t: LayerTransform) = t.copy(dx = t.dx * s, dy = t.dy * s)

        // ---- файлы
        val usedNames = HashSet(target.assetNames)
        val fileMap = LinkedHashMap<String, String>()
        val copies = ArrayList<FileCopy>()
        fun newRel(base: String): String {
            val clean = base.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "file" }
            var n = "e${rootId}_$clean"
            var k = 2
            while (n in usedNames) { n = "e${rootId}_${k}_$clean"; k++ }
            usedNames += n
            return "assets/$n"
        }
        fun file(rel: String, required: Boolean): String {
            if (rel.isEmpty()) return rel
            fileMap[rel]?.let { return it }
            val to = newRel(rel)
            fileMap[rel] = to
            copies += FileCopy(rel, to, required)
            return to
        }

        val fileFn: (String, Boolean) -> String = { r, q -> file(r, q) }

        // ---- слои
        val parentOf = src.regroup.toMap()
        val newMedia = ArrayList<MediaItem>()
        val bakes = ArrayList<Bake>()
        val props = HashMap<Int, LayerProps>()
        val regroup = ArrayList<Pair<Int, Int>>()
        val psdInfo = psd?.layers.orEmpty().associateBy { it.id }
        val defaultPsdName = "PSD"
        newMedia += MediaItem(rootId, MediaKind.GROUP, uniqueGroupName(name, dst), "")
        for (l in nodes) {
            val nid = idMap.getValue(l.id)
            val parentNew = (if (l.id < MEDIA_ID_BASE) (parentOf[l.id] ?: psdInfo[l.id]?.parentId ?: -1) else (parentOf[l.id] ?: -1)).let { p -> idMap[p] ?: rootId }
            regroup += nid to parentNew
            // 0.8.32: группа, собранная в VibeToon из слоёв PSD, получает id ниже MEDIA_ID_BASE (99999, 99998...) и живёт в
            // координатах PSD, но это медиа-группа (её нет среди записей PSD). Раньше она шла по ветке «слой PSD», не находилась
            // в разборе PSD и пропадала из дерева вместе с привязками детей.
            val ownItem = mediaById[l.id]
            if (l.id >= MEDIA_ID_BASE || ownItem != null) {
                if (ownItem == null) { lostNames += l.name; continue }
                val item = ownItem
                newMedia += remapMedia(item, nid, m, fileFn)
                src.layerProps[l.id]?.let { props[nid] = remapProps(it, m) }
            } else {
                val info = psdInfo[l.id]
                if (info == null) { lostNames += l.name; continue }
                val group = isGroup[l.id] == true
                val base = src.layerProps[l.id] ?: LayerProps(info.opacity, info.blendMode, false, info.isClipped && !group).normalized()
                props[nid] = remapProps(base.copy(visible = base.visible && info.isVisible, name = base.name), m)
                if (group) newMedia += MediaItem(nid, MediaKind.GROUP, info.name.ifBlank { defaultPsdName }, "")
                else {
                    val to = newRel("psd_${l.id}.png")
                    bakes += Bake(l.id, nid, to, info.width, info.height)
                    val x0 = fit.applyX(info.x.toFloat(), info.y.toFloat())
                    val y0 = fit.applyY(info.x.toFloat(), info.y.toFloat())
                    newMedia += MediaItem(nid, MediaKind.IMAGE, info.name.ifBlank { defaultPsdName }, to, info.width, info.height, x0, y0, info.width * s, info.height * s)
                }
            }
        }
        for (a in audio) newMedia += remapMedia(a, idMap.getValue(a.id), m, fileFn)

        // ---- порядок детей групп: явный список для корня элемента и каждой группы
        val stack = HashMap<Int, List<Int>>()
        val keptIds = nodes.mapTo(HashSet()) { it.id }
        val ordered = layers.filter { it.id in keptIds }
        for (p in listOf(StackOrder.ROOT) + nodes.filter { isGroup[it.id] == true }.map { it.id }) {
            val kids = StackOrder.children(ordered, p).mapNotNull { idMap[it] }
            if (kids.isNotEmpty()) stack[if (p == StackOrder.ROOT) rootId else idMap.getValue(p)] = kids
        }

        // ---- ключи, эффекты и base
        // 0.8.39 / 0.8.40: эффекты нормализуются по слотам ДО переноса дорожек, чтобы переназначенные слоты (и эффекты
        // камеры элемента, перенесённые на корневую группу rootId) сохранили 100 % своих ключей (в т.ч. MovePath).
        val camFxOwner = cameras.firstOrNull { src.fx[it]?.isNotEmpty() == true }
        val mTrack: (Int) -> Int? = { id -> idMap[id] }
        val mFxOwner: (Int) -> Int? = { id -> idMap[id] ?: if (camFxOwner != null && id == camFxOwner) rootId else null }
        val fx = LinkedHashMap<Int, List<com.vibetoon.domain.anim.Effect>>()
        val fxSlotRemap = HashMap<Pair<Int, Int>, Pair<Int, Int>>()
        val pendingFx = LinkedHashMap<Int, MutableList<Pair<Int, com.vibetoon.domain.anim.Effect>>>()
        for ((k, list) in src.fx) {
            val nid = mFxOwner(k) ?: continue
            val bucket = pendingFx.getOrPut(nid) { ArrayList() }
            for (e in list) {
                val mapped = if (e.cells == null) e else e.copy(cells = e.cells.mapTo(LinkedHashSet()) { c -> fileMap[c] ?: c })
                bucket += k to (mapped.sprite?.let { mapped.copy(sprite = file(it, true)) } ?: mapped)
            }
        }
        for ((nid, pairs) in pendingFx) {
            // если на один nid слились два источника (например, root и камера), дубликаты слотов сбрасываются для переназначения
            val seenSlots = HashSet<Int>()
            val prepared = pairs.map { (_, e) ->
                if (e.slot in 0 until EffectTracks.SLOTS && seenSlots.add(e.slot)) e else e.copy(slot = -1)
            }
            val normalized = EffectTracks.assignSlots(prepared)
            for (i in normalized.indices) {
                val oldOwner = pairs[i].first
                val oldSlot = pairs[i].second.slot.let { if (it in 0 until EffectTracks.SLOTS) it else i }
                fxSlotRemap[oldOwner to oldSlot] = nid to normalized[i].slot
            }
            if (normalized.isNotEmpty()) fx[nid] = normalized
        }
        fun remapAnyTrackId(id: Int): Int? {
            if (id < 0) {
                val v = -1L - id
                val per = (EffectTracks.SLOTS * EffectTracks.PARAMS).toLong()
                val oldOwner = (v / per).toInt()
                val rest = (v % per).toInt()
                val oldSlot = rest / EffectTracks.PARAMS
                val param = rest % EffectTracks.PARAMS
                val mapped = fxSlotRemap[oldOwner to oldSlot]
                if (mapped != null) {
                    val (n, newSlot) = mapped
                    return if (n > EffectTracks.MAX_LAYER) null else EffectTracks.id(n, newSlot, param)
                }
            }
            return remapTrackId(id, if (id < 0) mFxOwner else mTrack)
        }
        val base = HashMap<Int, LayerTransform>()
        for ((id, t) in src.base) {
            val nid = remapAnyTrackId(id) ?: continue
            base[nid] = if (id in idMap && fromPsd(id)) scaled(t) else t
        }
        // корневая группа ставит центр холста элемента в центр холста проекта (если размеры разные)
        val offX = (dst.meta.width - src.meta.width) / 2f
        val offY = (dst.meta.height - src.meta.height) / 2f
        if (offX != 0f || offY != 0f) base[rootId] = LayerTransform(dx = offX, dy = offY)
        val tracks = HashMap<Int, AnimationTrack>()
        for ((id, tr) in src.tracks) {
            val nid = remapAnyTrackId(id) ?: continue
            val keys = if (id in idMap && fromPsd(id)) tr.keys.map { it.copy(dx = it.dx * s, dy = it.dy * s) } else tr.keys
            tracks[nid] = AnimationTrack(nid, keys)
        }
        // 0.8.40: если элемент длиннее целевого проекта, длительность расширяется до конца элемента (анимация, маркеры и плашки не режутся)
        val duration = maxOf(dst.meta.durationFrames, src.meta.durationFrames).coerceAtLeast(1)
        fun <V> byNode(src0: Map<Int, V>): Map<Int, V> { val out = LinkedHashMap<Int, V>(); for ((k, v) in src0) idMap[k]?.let { out[it] = v }; return out }
        // 0.8.34: плашка «до конца элемента» в более длинном проекте - до конца проекта (см. [fitClip])
        val clips = LinkedHashMap<Int, Clip>()
        for ((k, c) in src.clips) {
            val n = idMap[k] ?: continue
            val item = mediaById[k]
            val extendable = item == null || (item.isVisual && item.kind != MediaKind.VIDEO)
            clips[n] = fitClip(c, src.meta.durationFrames, duration, extendable)
        }
        val links = LinkedHashMap<Int, Int>()
        for ((c, p) in src.links) { val nc = idMap[c] ?: continue; val np = idMap[p] ?: continue; links[nc] = np }
        // 0.8.34: суставы и концы костей заданы в координатах холста (SceneBuilder: pw0 кости = IDENTITY), а не в группе
        // элемента. Корневая группа сдвигает содержимое на (offX, offY) - кости сдвигаются так же. Раньше они оставались
        // в координатах холста элемента: при другом размере холста проекта поворот кости шёл вокруг чужой точки, а
        // скининг тянул вершины к старым костям - тонкие детали (провода) «улетали» к центру или растягивались.
        val bones = src.bones.map { b -> Bone(idMap.getValue(b.id), b.name, b.hx + offX, b.hy + offY, b.tx + offX, b.ty + offY, b.independentRot, b.strength, if (b.layer != 0) idMap[b.layer] ?: 0 else 0, b.rotInherit) }
        val skins = LinkedHashMap<Int, Map<Int, Float>>()
        for ((layer, w) in src.skins) { val nl = idMap[layer] ?: continue; skins[nl] = w.entries.mapNotNull { (b, v) -> idMap[b]?.let { it to v } }.toMap() }
        val pivots = LinkedHashMap<Int, Pair<Float, Float>>()
        for ((id, p) in src.pivots) { val n = idMap[id] ?: continue; pivots[n] = if (fromPsd(id)) fit.applyX(p.first, p.second) to fit.applyY(p.first, p.second) else p }
        val anchors = LinkedHashMap<Int, GroupDeformationAnchor>()
        for ((id, a) in src.groupDeformationAnchors) {
            val n = idMap[id] ?: continue
            anchors[n] = if (fromPsd(id)) GroupDeformationAnchor(fit.applyX(a.x, a.y), fit.applyY(a.x, a.y), a.width * s, a.height * s) else a
        }
        val meshCells = byNode(src.meshCells).mapValues { (_, f) -> fileMap[f] ?: f }

        // ---- 2D-контроллеры, папки, физика
        val pads = src.paramPads.map { p ->
            val psdLayer = { l: Int -> l in idMap && fromPsd(l) }
            val targets = p.targets.mapNotNull { t ->
                val nl = idMap[t.layer] ?: return@mapNotNull null
                val xf = if (psdLayer(t.layer)) t.xforms.map { a -> a?.copyOf()?.also { if (it.size > PadXf.DY) { it[PadXf.DX] *= s; it[PadXf.DY] *= s } } } else t.xforms
                com.vibetoon.domain.anim.PadTarget(nl, t.vertexCount, t.shapes, xf, t.defs)
            }
            ParamPad(padMap.getValue(p.id), p.name, targets, p.x, p.y, p.linked, p.color, if (p.folder >= 0) folderMap[p.folder] ?: -1 else -1)
        }
        val folders = src.paramFolders.map { f -> ParamFolder(folderMap.getValue(f.id), f.name, f.color) }
        val physics = src.padPhysics.map { g ->
            g.copy(id = physMap.getValue(g.id), input = if (g.input >= 0) padMap[g.input] ?: -1 else g.input,
                outs = g.outs.mapNotNull { o -> padMap[o.pad]?.let { o.copy(pad = it) } })
        }

        val fragment = ProjectData(
            meta = dst.meta.copy(durationFrames = duration),
            base = base, tracks = tracks, media = newMedia, clips = clips, links = links, bones = bones, regroup = regroup,
            warps = src.warps.mapNotNullTo(LinkedHashSet()) { idMap[it] },
            meshes = byNode(src.meshes),
            persps = src.persps.mapNotNullTo(LinkedHashSet()) { idMap[it] },
            skins = skins, turbs = byNode(src.turbs), fx = fx, pins = byNode(src.pins), layerProps = props,
            groupDeformationAnchors = anchors, warpGridSizes = byNode(src.warpGridSizes), denseWarps = byNode(src.denseWarps),
            pivots = pivots, stackOrder = stack,
            markers = src.markers.filter { it in 0 until duration }.distinct(),
            markerNames = src.markerNames.filterKeys { it in 0 until duration },
            meshCells = meshCells, meshDrafts = byNode(src.meshDrafts),
            paramPads = pads, paramFolders = folders, padPhysics = physics
        )
        return Plan(rootId, newMedia[0].name, fragment, copies, bakes, idMap, padMap, folderMap, physMap, lostNames.size, lostNames, notDrawn.coerceAtLeast(0))
    }

    /**
     * 0.8.34: плашка узла элемента в проекте длиной [dstDuration]. Плашка, которая в элементе шла до его последнего кадра
     * ([srcDuration]), в более длинном проекте идёт до конца проекта: иначе слои с такой плашкой (руки, глаза) исчезали
     * на кадре [srcDuration] при Play, а слои без своей плашки (весь проект) оставались - персонаж «разваливался».
     * Ключи не сдвигаются: после последнего ключа слой держит позу, как и остальные слои. [extendable] = false (видео,
     * звук: длина задана источником) - без продления. Плашка за концом проекта обрезается, как раньше ([Clip.clamped]).
     */
    fun fitClip(c: Clip, srcDuration: Int, dstDuration: Int, extendable: Boolean = true): Clip {
        val d = dstDuration.coerceAtLeast(1)
        val grown = if (extendable && !c.loop && srcDuration in 1 until d && c.end == srcDuration && c.start < srcDuration) c.copy(end = d) else c
        return if (grown.end > d || grown.start >= d) Clip.clamped(grown.start, grown.end, d, grown) else grown
    }

    private fun remapProps(p: LayerProps, m: (Int) -> Int?): LayerProps =
        p.copy(mask = if (p.mask >= 0) m(p.mask) ?: -1 else -1, path = if (p.path >= 0) m(p.path) ?: -1 else -1)

    private fun remapMedia(item: MediaItem, nid: Int, m: (Int) -> Int?, file: (String, Boolean) -> String): MediaItem {
        val regenerable = item.vector && item.vectors.isNotEmpty() && item.cells.isEmpty()
        val needsFile = item.kind == MediaKind.IMAGE || item.kind == MediaKind.VIDEO || item.kind == MediaKind.AUDIO
        val cells = item.cells.map { c ->
            c.copy(file = file(c.file, true), layers = com.vibetoon.domain.project.CelStack.remapped(c.layers) { file(it, true) })
        }
        val shared = item.celLayers.map { if (it.file.isEmpty()) it else it.copy(file = file(it.file, true)) }
        val f = when {
            item.file.isEmpty() -> item.file
            // у покадрового слоя файл слоя - обычно его первый рисунок (уже переведён выше)
            item.cells.isNotEmpty() -> file(item.file, false)
            else -> file(item.file, needsFile && !regenerable)
        }
        val pathBounds = if (item.kind == MediaKind.PATH && (item.w <= 0f || item.h <= 0f)) {
            PathLayerMath.pathOfCached(item.vectors)?.let { PathLayerMath.bounds(it, 8f) }
        } else null
        return item.copy(
            id = nid, file = f, cells = cells, celLayers = shared,
            x = pathBounds?.get(0) ?: item.x,
            y = pathBounds?.get(1) ?: item.y,
            w = pathBounds?.get(2) ?: item.w,
            h = pathBounds?.get(3) ?: item.h,
            symRef = if (item.symRef != 0) m(item.symRef) ?: 0 else 0,
            markers = item.markers.map { mk -> if (mk.thumb.isEmpty()) mk else mk.copy(thumb = file(mk.thumb, false)) }
        )
    }

    /** Имя корневой группы: имя элемента, при повторе - «Имя (2)», «Имя (3)»... */
    fun uniqueGroupName(name: String, dst: ProjectData): String {
        val base = name.trim().ifEmpty { "Элемент" }
        val taken = HashSet<String>()
        for (it in dst.media) if (it.kind == MediaKind.GROUP) taken += it.name
        for ((_, p) in dst.layerProps) p.name?.let { taken += it }
        if (base !in taken) return base
        var k = 2
        while ("$base ($k)" in taken) k++
        return "$base ($k)"
    }

    // ------------------------------------------------------------------ слияние

    /** Проект после вставки: всё прежнее без изменений плюс [Plan.fragment]; корневая группа - наверху корня. */
    fun merge(dst: ProjectData, plan: Plan): ProjectData {
        val f = plan.fragment
        val stack = HashMap(dst.stackOrder)
        stack.putAll(f.stackOrder)
        dst.stackOrder[StackOrder.ROOT]?.let { stack[StackOrder.ROOT] = it + plan.rootId }
        // 0.8.39: осиротевшие дорожки/base от ранее удалённых слоёв с переиспользованным id не должны перебивать
        // параметры эффектов или деформеров только что вставленного элемента
        val freshOwners = HashSet<Int>(plan.idMap.size + 1).apply { add(plan.rootId); addAll(plan.idMap.values) }
        fun staleTrack(id: Int): Boolean = TrackGroups.ownerOf(id) in freshOwners
        val cleanBase = if (dst.base.keys.any(::staleTrack)) dst.base.filterKeys { !staleTrack(it) } else dst.base
        val cleanTracks = if (dst.tracks.keys.any(::staleTrack)) dst.tracks.filterKeys { !staleTrack(it) } else dst.tracks
        val oldDur = dst.meta.durationFrames
        val newDur = maxOf(oldDur, f.meta.durationFrames).coerceAtLeast(1)
        val dstClips = if (newDur > oldDur && dst.clips.isNotEmpty()) {
            val dstById = dst.media.associateBy { it.id }
            dst.clips.mapValues { (id, c) ->
                val item = dstById[id]
                val extendable = item == null || (item.isVisual && item.kind != MediaKind.VIDEO)
                fitClip(c, oldDur, newDur, extendable)
            }
        } else dst.clips
        return dst.copy(
            meta = if (newDur > oldDur) dst.meta.copy(durationFrames = newDur) else dst.meta,
            base = cleanBase + f.base,
            tracks = cleanTracks + f.tracks,
            media = dst.media + f.media,
            clips = dstClips + f.clips,
            links = dst.links + f.links,
            bones = dst.bones + f.bones,
            regroup = dst.regroup + f.regroup,
            warps = dst.warps + f.warps,
            meshes = dst.meshes + f.meshes,
            persps = dst.persps + f.persps,
            skins = dst.skins + f.skins,
            turbs = dst.turbs + f.turbs,
            fx = dst.fx + f.fx,
            pins = dst.pins + f.pins,
            layerProps = dst.layerProps + f.layerProps,
            groupDeformationAnchors = dst.groupDeformationAnchors + f.groupDeformationAnchors,
            warpGridSizes = dst.warpGridSizes + f.warpGridSizes,
            denseWarps = dst.denseWarps + f.denseWarps,
            pivots = dst.pivots + f.pivots,
            stackOrder = stack,
            markers = (dst.markers + f.markers).distinct().sorted(),
            markerNames = f.markerNames + dst.markerNames,
            meshCells = dst.meshCells + f.meshCells,
            meshDrafts = dst.meshDrafts + f.meshDrafts,
            paramPads = dst.paramPads + f.paramPads,
            paramFolders = dst.paramFolders + f.paramFolders,
            padPhysics = dst.padPhysics + f.padPhysics
        )
    }
}
