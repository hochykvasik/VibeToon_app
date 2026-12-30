package com.vibetoon.domain.perf

import java.util.concurrent.atomic.AtomicLong

/** Coalescing для быстрого скраббинга. Устаревший запрос не может опубликовать результат. */
class OnionTaskGate {
    // AtomicLong: токен читается с потоков декода, обычный var не гарантировал видимость нового поколения.
    private val generation = AtomicLong(0L)
    fun next(): Long = generation.incrementAndGet()
    fun isCurrent(token: Long): Boolean = token == generation.get()
    fun cancel(): Long = generation.incrementAndGet()
}
