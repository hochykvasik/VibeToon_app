package com.vibetoon.domain.anim

/**
 * 0.6.0: несколько независимых цепочек пинов на одном рисунке (две пряди, хвост и ухо, две руки). Пины одной цепочки
 * (одинаковый [Pin.chain]) образуют свой путь (Deform Path) или, если пин в цепочке один, - свой ARAP-деформер;
 * цепочки считаются от одной и той же формы, их вклады складываются ([PuppetMath.addTo]). Пины не переупорядочиваются:
 * индексы пинов (ключи и смещения под [PuppetMath.pinId]) не меняются, порядок точек пути - порядок добавления.
 */
object PinChains {
    /** Наибольший номер цепочки (не больше числа пинов). */
    const val MAX_CHAIN = PuppetMath.MAX_PINS - 1

    fun clampChain(c: Int): Int = c.coerceIn(0, MAX_CHAIN)

    /** Индексы пинов по цепочкам в порядке первого появления цепочки; внутри цепочки - порядок пинов. */
    fun groups(pins: List<Pin>): List<IntArray> {
        if (pins.isEmpty()) return emptyList()
        val order = LinkedHashMap<Int, ArrayList<Int>>()
        for ((i, p) in pins.withIndex()) order.getOrPut(p.chain) { ArrayList() }.add(i)
        return order.values.map { it.toIntArray() }
    }

    /** Сколько цепочек на рисунке. */
    fun count(pins: List<Pin>): Int = pins.mapTo(HashSet()) { it.chain }.size

    /** Номер для новой цепочки: на 1 больше наибольшего занятого (0 - пинов нет). */
    fun next(pins: List<Pin>): Int = if (pins.isEmpty()) 0 else clampChain((pins.maxOf { it.chain }) + 1)

    /**
     * Цепочка, в которую ляжет новый пин: [current] (выбранная или только что начатая кнопкой «Новая цепочка»), если она
     * допустима; иначе - цепочка выбранного пина [selected], иначе 0.
     */
    fun target(pins: List<Pin>, current: Int?, selected: Int): Int =
        current?.let { clampChain(it) } ?: pins.getOrNull(selected)?.chain ?: 0

    /** Номер цепочки по порядку (1, 2, ...) для подписи «Цепочка 2/3»; -1 - такой цепочки ещё нет (новая). */
    fun ordinal(pins: List<Pin>, chain: Int): Int {
        val ids = groups(pins).map { pins[it[0]].chain }
        val i = ids.indexOf(chain)
        return if (i < 0) -1 else i + 1
    }

    /**
     * Отрезки цепочек для оверлея: пары индексов пинов (a, b) подряд внутри каждой цепочки - линия пути через пины.
     */
    fun links(pins: List<Pin>): IntArray {
        val out = ArrayList<Int>()
        for (g in groups(pins)) for (i in 0 until g.size - 1) { out += g[i]; out += g[i + 1] }
        return out.toIntArray()
    }
}
