package com.vibetoon.domain.element

import com.vibetoon.domain.project.MediaKind
import com.vibetoon.domain.project.MiniJson
import com.vibetoon.domain.project.ProjectArchive
import com.vibetoon.domain.project.ProjectData

/** Элементы глобальной библиотеки: id папок элементов отличаются от id проектов префиксом. */
object ElementIds {
    const val PREFIX = "el_"
    fun isElement(id: String?): Boolean = id != null && id.startsWith(PREFIX)
    fun newId(uuid: String): String = PREFIX + uuid.replace("-", "").take(10)
}

/**
 * Состав элемента (для карточки, манифеста .vtelem и проверки целостности): слои, группы, сетки, Warp, Perspective,
 * пины, кости, 2D-контроллеры, их папки, группы физики, дорожки ключей и файлы (текстуры). Слои и группы PSD-источника
 * считаются, когда известен разбор PSD ([psdLayers], [psdGroups]).
 */
data class ElementStats(
    val layers: Int = 0,
    val groups: Int = 0,
    val meshes: Int = 0,
    val warps: Int = 0,
    val persps: Int = 0,
    val pins: Int = 0,
    val bones: Int = 0,
    val controllers: Int = 0,
    val folders: Int = 0,
    val physics: Int = 0,
    val keys: Int = 0,
    val textures: Int = 0
) {
    /** Поле, его подпись (переводится в интерфейсе) и значение - для сравнения и показа. */
    fun fields(): List<Pair<String, Int>> = listOf(
        "Слои" to layers, "Группы" to groups, "Сетки Mesh" to meshes, "Warp" to warps, "Perspective" to persps,
        "Пины" to pins, "Кости" to bones, "2D-контроллеры" to controllers, "Папки контроллеров" to folders,
        "Группы физики" to physics, "Ключи" to keys, "Текстуры" to textures
    )

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "layers" to layers, "groups" to groups, "meshes" to meshes, "warps" to warps, "persps" to persps, "pins" to pins,
        "bones" to bones, "controllers" to controllers, "folders" to folders, "physics" to physics, "keys" to keys, "textures" to textures
    )

    companion object {
        fun of(d: ProjectData, psdLayers: Int = 0, psdGroups: Int = 0): ElementStats = ElementStats(
            layers = d.media.count { it.isVisual && it.kind != MediaKind.GROUP && it.kind != MediaKind.CAMERA && !it.isRig } + psdLayers,
            groups = d.media.count { it.kind == MediaKind.GROUP } + psdGroups,
            meshes = d.meshes.size,
            warps = d.warps.size,
            persps = d.persps.size,
            pins = d.pins.values.sumOf { it.size },
            bones = d.bones.size,
            controllers = d.paramPads.size,
            folders = d.paramFolders.size,
            physics = d.padPhysics.size,
            keys = d.tracks.values.sumOf { it.keys.size } + d.paramPads.sumOf { it.x.keys.size + it.y.keys.size },
            textures = ProjectArchive.referencedFiles(d).size
        )

        fun fromMap(o: Map<*, *>?): ElementStats {
            if (o == null) return ElementStats()
            fun i(k: String) = (o[k] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
            return ElementStats(i("layers"), i("groups"), i("meshes"), i("warps"), i("persps"), i("pins"), i("bones"),
                i("controllers"), i("folders"), i("physics"), i("keys"), i("textures"))
        }
    }
}

/** Расхождение проверки целостности: подпись поля, ожидалось и получилось. */
data class Mismatch(val field: String, val expected: Int, val actual: Int)

/** Итог проверки целостности копии: расхождения счётчиков и недостающие / изменённые текстуры. */
data class Integrity(val mismatches: List<Mismatch>, val missingTextures: List<String>) {
    val ok: Boolean get() = mismatches.isEmpty() && missingTextures.isEmpty()

    companion object {
        fun compare(expected: ElementStats, actual: ElementStats, missing: List<String>): Integrity {
            val a = actual.fields()
            val out = ArrayList<Mismatch>()
            expected.fields().forEachIndexed { i, (name, v) -> if (a[i].second != v) out += Mismatch(name, v, a[i].second) }
            return Integrity(out, missing)
        }
    }
}

/** element_manifest.json архива .vtelem. */
data class ElementManifest(
    val formatVersion: Int,
    val appVersion: String,
    val id: String,
    val name: String,
    val createdAt: Long,
    val stats: ElementStats,
    val canvasW: Int,
    val canvasH: Int,
    /** Версия project.json внутри архива. */
    val projectVersion: Int = 0
) {
    fun encode(): String = MiniJson.stringify(linkedMapOf<String, Any?>(
        "app" to "VibeToon",
        "kind" to ElementArchive.KIND,
        "formatVersion" to formatVersion,
        "appVersion" to appVersion,
        "id" to id,
        "name" to name,
        "createdAt" to createdAt,
        "stats" to stats.toMap(),
        "canvasSize" to linkedMapOf("width" to canvasW, "height" to canvasH),
        "projectVersion" to projectVersion
    ), pretty = true)

    companion object {
        /**
         * Разбор манифеста. Поля старых и неполных манифестов получают безопасные значения; не JSON или чужой «kind» -
         * [ElementArchive.ElementException] (DAMAGED / NOT_ELEMENT).
         */
        fun decode(text: String): ElementManifest {
            val root = runCatching { MiniJson.parse(text) as? Map<*, *> }.getOrNull()
                ?: throw ElementArchive.ElementException(ElementArchive.Reason.DAMAGED)
            val kind = root["kind"] as? String
            if (kind != null && kind != ElementArchive.KIND) throw ElementArchive.ElementException(ElementArchive.Reason.NOT_ELEMENT)
            val size = root["canvasSize"] as? Map<*, *>
            return ElementManifest(
                formatVersion = (root["formatVersion"] as? Number)?.toInt() ?: 1,
                appVersion = root["appVersion"] as? String ?: "",
                id = root["id"] as? String ?: "",
                name = (root["name"] as? String)?.trim().orEmpty(),
                createdAt = (root["createdAt"] as? Number)?.toLong() ?: 0L,
                stats = ElementStats.fromMap(root["stats"] as? Map<*, *>),
                canvasW = (size?.get("width") as? Number)?.toInt() ?: 0,
                canvasH = (size?.get("height") as? Number)?.toInt() ?: 0,
                projectVersion = (root["projectVersion"] as? Number)?.toInt() ?: 0
            )
        }
    }
}
