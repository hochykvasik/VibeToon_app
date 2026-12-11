package com.vibetoon.domain.project

import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadKey
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.ParamPadMath
import com.vibetoon.domain.anim.PadTarget
import com.vibetoon.domain.anim.PadXf

/**
 * 0.8.8 (Бета): 2D-контроллеры в «.tsproj» - ключ «paramPads» (старые версии его пропускают). Хранится всё: имя,
 * привязанные слои с сеткой (у каждого - свои формы узлов), связаны ли оси, оси (имя, деления, подписи узлов, значение, ключи таймлайна) и формы узлов (ΔV).
 * Чтение терпимо к повреждениям: неверные числа зажимаются, формы неподходящей длины и узлы вне сетки пропускаются.
 */
object ParamPadJson {
    const val KEY = "paramPads"
    private const val MAX_NAME = 40

    fun toJson(pads: List<ParamPad>): List<Map<String, Any?>> = pads.map { p ->
        linkedMapOf<String, Any?>(
            "id" to p.id, "n" to p.name, "lk" to p.linked,
            "x" to axis(p.x), "y" to axis(p.y),
            // 0.8.8: привязанные слои по порядку, у каждого - число вершин сетки и формы по узлам
            "t" to p.targets.map { t ->
                linkedMapOf<String, Any?>("ly" to t.layer, "vc" to t.vertexCount, "s" to shapesJson(t.shapes, p.nodeCount)).also { m ->
                    // 0.8.12: трансформации узлов (Δx, Δy, ln sx, ln sy, Δθ) - только если есть (старые версии пропускают)
                    if (t.xfCount > 0) m["tr"] = shapesJson(t.xforms, p.nodeCount)
                }
            }
        )
    }

    private fun shapesJson(shapes: List<FloatArray?>, nodes: Int): Map<String, Any?> = linkedMapOf<String, Any?>().also { m ->
        for (i in 0 until nodes) shapes.getOrNull(i)?.let { m[i.toString()] = MiniJson.Compact(it.asList()) }
    }

    private fun readTarget(o: Map<*, *>, nodes: Int): PadTarget? {
        val ly = (o["ly"] as? Number)?.toInt() ?: return null
        if (ly < 0) return null
        val vc = ((o["vc"] as? Number)?.toInt() ?: 0).coerceIn(0, com.vibetoon.domain.anim.MeshMath.MAX_VERTS)
        val shapes = arrayOfNulls<FloatArray>(nodes)
        (o["s"] as? Map<*, *>)?.forEach { (k, v) ->
            val n = (k as? String)?.toIntOrNull() ?: return@forEach
            if (n !in 0 until nodes) return@forEach
            val vals = (v as? List<*>) ?: return@forEach
            if (vc == 0 || vals.size != vc * 2) return@forEach
            shapes[n] = FloatArray(vals.size) { i -> (vals[i] as? Number)?.toFloat()?.takeIf { f -> f.isFinite() } ?: 0f }
        }
        // 0.8.12: трансформации узлов; неверная длина и узлы вне сетки пропускаются, числа зажимаются (PadXf.clean)
        val xf = arrayOfNulls<FloatArray>(nodes)
        var anyXf = false
        (o["tr"] as? Map<*, *>)?.forEach { (k, v) ->
            val n = (k as? String)?.toIntOrNull() ?: return@forEach
            if (n !in 0 until nodes) return@forEach
            val vals = (v as? List<*>) ?: return@forEach
            if (vals.size != PadXf.SIZE) return@forEach
            xf[n] = PadXf.clean(FloatArray(vals.size) { i -> (vals[i] as? Number)?.toFloat()?.takeIf { f -> f.isFinite() } ?: 0f })
            anyXf = true
        }
        return PadTarget(ly, vc, shapes.toList(), if (anyXf) xf.toList() else emptyList())
    }

    private fun axis(a: PadAxis): Map<String, Any?> = linkedMapOf<String, Any?>("n" to a.name, "d" to a.divisions, "v" to a.value.toDouble()).also { m ->
        if (a.labels.any { it.isNotEmpty() }) m["l"] = a.labels
        if (a.keys.isNotEmpty()) m["k"] = MiniJson.Compact(a.keys.flatMap { listOf(it.frame.toDouble(), it.value.toDouble()) })
    }

    fun fromJson(raw: Any?): List<ParamPad> {
        val list = raw as? List<*> ?: return emptyList()
        val out = ArrayList<ParamPad>()
        val ids = HashSet<Int>()
        for (item in list) {
            if (out.size >= ParamPad.MAX_PADS) break
            val o = item as? Map<*, *> ?: continue
            val id = (o["id"] as? Number)?.toInt() ?: continue
            if (id < 0 || !ids.add(id)) continue
            val x = readAxis(o["x"], 1, "X") ?: continue
            val y = readAxis(o["y"], 0, "Y") ?: continue
            val nodes = x.nodes * y.nodes
            val targets = ArrayList<PadTarget>()
            val seen = HashSet<Int>()
            val list2 = o["t"] as? List<*>
            if (list2 != null) {
                for (t in list2) {
                    if (targets.size >= ParamPad.MAX_LAYERS) break
                    val tg = (t as? Map<*, *>)?.let { readTarget(it, nodes) } ?: continue
                    if (seen.add(tg.layer)) targets += tg
                }
            } else readTarget(o, nodes)?.let { targets += it }   // ранняя сборка 0.8.8: один слой - «ly», «vc», «s»
            out += ParamPad(id, name(o["n"], "2D"), targets, x, y, o["lk"] != false)
        }
        return out
    }

    private fun readAxis(raw: Any?, minDiv: Int, def: String): PadAxis? {
        val a = raw as? Map<*, *> ?: return null
        val d = ((a["d"] as? Number)?.toInt() ?: return null).coerceIn(minDiv, ParamPad.MAX_DIV)
        val labels = (a["l"] as? List<*>).orEmpty().take(d + 1).map { name(it, "") }
        val v = ParamPadMath.clamp01((a["v"] as? Number)?.toFloat() ?: 0f)
        val flat = (a["k"] as? List<*>).orEmpty()
        val keys = java.util.TreeMap<Int, PadKey>()
        var i = 0
        while (i + 1 < flat.size) {
            val f = (flat[i] as? Number)?.toDouble()
            val kv = (flat[i + 1] as? Number)?.toFloat()
            if (f != null && kv != null && f.isFinite() && f >= 0 && f < Int.MAX_VALUE) keys[f.toInt()] = PadKey(f.toInt(), ParamPadMath.clamp01(kv))
            i += 2
        }
        return PadAxis(name(a["n"], def), d, labels, v, keys.values.toList())
    }

    /** Имя без переводов строк, не длиннее [MAX_NAME]; пустое - [def]. */
    fun name(raw: Any?, def: String): String {
        val s = (raw as? String).orEmpty().replace('\n', ' ').replace('\r', ' ').trim().take(MAX_NAME)
        return s.ifEmpty { def }
    }
}
