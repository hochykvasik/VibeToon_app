package com.vibetoon.domain.project

import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PhysOut
import com.vibetoon.domain.anim.PhysSeg

/**
 * 0.8.25 (Бета): группы физики 2D-контроллеров в «.tsproj» - ключ «padPhysics» (старые версии его пропускают).
 * Хранится: имя, вкл., входной контроллер и веса осей, звенья (жёсткость, затухание, влияние, отклик), выходы
 * (контроллер, ось, компонента, звено, множитель). Чтение терпимо: числа зажимаются (PhysGroup.clean), выходы на
 * несуществующие контроллеры и группы без входа пропускаются, повтор id - пропуск.
 * 0.8.27: «Тип» осей входа («ixd», «iyd») и «Дыхание» («b» размах, «bd» тип, «br» циклов в минуту) - только если
 * не по умолчанию; группа только с «Дыханием» хранится без контроллера входа («in» = -1).
 * 0.8.30: «bl» = true - «Дыхание» без шва на стыке цикла (нет ключа - выкл., как в файлах 0.8.27-0.8.29). Групп до
 * [PhysMath.MAX_GROUPS] = 50 (0.8.32; было 32); файлы 0.8.25+ читаются без изменений.
 */
object PadPhysicsJson {
    const val KEY = "padPhysics"

    fun toJson(groups: List<PhysGroup>): List<Map<String, Any?>> = groups.map { g ->
        linkedMapOf<String, Any?>(
            "id" to g.id, "n" to g.name, "in" to g.input,
            "ix" to g.inX.toDouble(), "iy" to g.inY.toDouble(),
            "s" to g.segs.map { s -> MiniJson.Compact(listOf(s.stiffness.toDouble(), s.damping.toDouble(), s.influence.toDouble(), s.response.toDouble())) },
            "o" to g.outs.map { o -> MiniJson.Compact(listOf(o.pad, o.axis, o.comp, o.seg, o.scale.toDouble())) }
        ).also { m ->
            if (!g.enabled) m["off"] = true
            // 0.8.27: «Тип» осей входа и «Дыхание» - только если не по умолчанию (файлы 0.8.25/0.8.26 не меняются)
            if (g.inXDir != 0) m["ixd"] = g.inXDir
            if (g.inYDir != 1) m["iyd"] = g.inYDir
            if (g.breath != 0f) { m["b"] = g.breath.toDouble(); m["bd"] = g.breathDir; m["br"] = g.breathRate.toDouble() }
            if (g.breathLoop) m["bl"] = true
        }
    }

    /** [padIds] - id существующих контроллеров (null - не проверять). */
    fun fromJson(raw: Any?, padIds: Set<Int>?): List<PhysGroup> {
        val list = raw as? List<*> ?: return emptyList()
        val out = ArrayList<PhysGroup>()
        val ids = HashSet<Int>()
        for (item in list) {
            if (out.size >= PhysMath.MAX_GROUPS) break
            val o = item as? Map<*, *> ?: continue
            val id = (o["id"] as? Number)?.toInt() ?: continue
            val input = (o["in"] as? Number)?.toInt() ?: continue
            if (id < 0 || !ids.add(id)) continue
            val breath = (o["b"] as? Number)?.toFloat() ?: 0f
            // 0.8.27: группа только с «Дыханием» - без контроллера входа (-1)
            val noPad = padIds != null && input !in padIds
            if (noPad && breath == 0f) continue
            val segs = (o["s"] as? List<*>).orEmpty().mapNotNull { v ->
                val a = v as? List<*> ?: return@mapNotNull null
                fun f(i: Int, d: Float) = (a.getOrNull(i) as? Number)?.toFloat() ?: d
                PhysSeg(f(0, 0.45f), f(1, 0.3f), f(2, 1f), f(3, 1f))
            }
            val outs = (o["o"] as? List<*>).orEmpty().mapNotNull { v ->
                val a = v as? List<*> ?: return@mapNotNull null
                val pad = (a.getOrNull(0) as? Number)?.toInt() ?: return@mapNotNull null
                if (padIds != null && pad !in padIds) return@mapNotNull null
                PhysOut(pad, (a.getOrNull(1) as? Number)?.toInt() ?: 0, (a.getOrNull(2) as? Number)?.toInt() ?: 0,
                    (a.getOrNull(3) as? Number)?.toInt() ?: -1, (a.getOrNull(4) as? Number)?.toFloat() ?: 1f)
            }
            out += PhysGroup(id, ParamPadJson.name(o["n"], "Физика"), if (noPad) com.vibetoon.domain.anim.PhysIo.NO_PAD else input, segs, outs,
                (o["ix"] as? Number)?.toFloat() ?: 1f, (o["iy"] as? Number)?.toFloat() ?: 1f, o["off"] != true,
                (o["ixd"] as? Number)?.toInt() ?: 0, (o["iyd"] as? Number)?.toInt() ?: 1,
                breath, (o["bd"] as? Number)?.toInt() ?: 0, (o["br"] as? Number)?.toFloat() ?: PhysMath.BREATH_DEF,
                o["bl"] == true).clean()
        }
        return out
    }
}
