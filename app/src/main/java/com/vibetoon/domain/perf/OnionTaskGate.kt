package com.vibetoon.domain.perf

/** Coalescing для быстрого скраббинга. Устаревший запрос не может опубликовать результат. */
class OnionTaskGate {
    private var generation = 0L
    fun next(): Long = ++generation
    fun isCurrent(token: Long): Boolean = token == generation
    fun cancel(): Long = ++generation
}
