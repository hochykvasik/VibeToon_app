package com.vibetoon.data

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.vibetoon.domain.perf.BudgetLru
import com.vibetoon.domain.perf.CellCacheKey
import com.vibetoon.domain.perf.CellCachePolicy
import kotlinx.coroutines.asCoroutineDispatcher
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Спринт 31: кэш и предзагрузка декодированных рисунков покадровых слоёв.
 *
 * - Пул декодирования из [CellCachePolicy.decodeThreads] потоков (разные слои декодируются параллельно,
 *   импорт и PSD остаются на своём однопоточном диспетчере).
 * - LRU по байтам ([CellCachePolicy.budgetBytes]); ключ - путь + время изменения + размер файла, поэтому
 *   после сохранения кисти старая картинка не показывается. Вытесненные Bitmap не освобождаются вручную
 *   (их может в этот момент копировать JNI) - память возвращает сборщик мусора.
 * - Предзагрузка следующих рисунков по направлению воспроизведения - на отдельном низкоприоритетном потоке,
 *   чтобы не задерживать декод рисунка, нужного прямо сейчас. На устройствах с малой памятью выключена.
 */
class CellFrameCache(context: Context, private val importer: MediaImporter) {
    private val lowRam: Boolean
    private val baseBudget: Long
    val threads: Int

    init {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        lowRam = am?.isLowRamDevice == true
        baseBudget = CellCachePolicy.budgetBytes(am?.memoryClass ?: 0, lowRam)
        threads = CellCachePolicy.decodeThreads(Runtime.getRuntime().availableProcessors(), lowRam)
    }

    private val counter = AtomicInteger()
    private val executor = Executors.newFixedThreadPool(threads) { r ->
        Thread(r, "vt-cells-${counter.incrementAndGet()}").also { it.isDaemon = true }
    }
    /** Диспетчер декодирования рисунков покадровых слоёв и кальки. */
    val dispatcher = executor.asCoroutineDispatcher()
    private val prefetchExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "vt-cells-prefetch").also { it.isDaemon = true; it.priority = Thread.NORM_PRIORITY - 2 }
    }
    private val lru = BudgetLru<CellCacheKey, Bitmap>(baseBudget, { it.allocationByteCount.toLong() })
    /** 0.4.0: последний заказ предзагрузки (более ранний, ещё не начатый, заменяется) и идёт ли разбор очереди. */
    private val nextBatch = java.util.concurrent.atomic.AtomicReference<List<File>?>(null)
    private val prefetchRunning = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var generation = 0
    /** Поколение «новейшего кадра главнее»: загрузка старого поколения отменяется до старта декода. */
    private val loadGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    /** Декодированный рисунок; [owned] - не в кэше, вызывающий освобождает его сам (recycle) после загрузки. */
    class Frame(val bitmap: Bitmap, val owned: Boolean)

    val budgetBytes: Long get() = lru.budgetBytes
    val prefetchEnabled: Boolean get() = !lowRam && lru.budgetBytes > 0

    private fun keyOf(file: File): CellCacheKey? =
        if (!file.isFile) null else CellCacheKey(file.absolutePath, file.lastModified(), file.length())

    /** Блокирующий вызов (на [dispatcher]): рисунок из кэша или декод с записью в кэш. */
    fun load(file: File): Frame {
        val key = keyOf(file)
        if (key != null) lru.get(key)?.let { if (!it.isRecycled) return Frame(it, false) }
        val bmp = importer.decodeImage(file).bitmap
        return if (remember(file, key, bmp)) Frame(bmp, false) else Frame(bmp, true)
    }

    /** Текущее поколение приоритетных загрузок; вызывающий фиксирует его перед постановкой в очередь. */
    fun loadGeneration(): Long = loadGeneration.get()

    /** Плейхед ушёл на следующий кадр: все ещё не начавшиеся загрузки младших поколений пропускаются. */
    fun bumpLoadGeneration(): Long = loadGeneration.incrementAndGet()

    /**
     * Как [load], но только для поколения [generation]: если за время ожидания в очереди кадр сменился,
     * возвращается null до декода (очередь пула не тратит потоки на устаревшие кадры). Декод, успевший
     * начаться, при смене поколения не публикуется и освобождается здесь же.
     */
    fun loadCurrent(file: File, generation: Long): Frame? {
        if (generation != loadGeneration.get()) return null
        val key = keyOf(file)
        if (key != null) lru.get(key)?.let { if (!it.isRecycled) return Frame(it, false) }
        if (generation != loadGeneration.get()) return null
        val bmp = importer.decodeImage(file).bitmap
        if (generation != loadGeneration.get()) {
            // Кадр ушёл, но битмап уже декодирован и валиден: положим в кэш - возврат к этому файлу (и повторные
            // заходы при скраббе/Play) не декодируют заново. Вызывающему не отдаём: публикация - за ним.
            if (!remember(file, key, bmp)) bmp.recycle()
            return null
        }
        return if (remember(file, key, bmp)) Frame(bmp, false) else Frame(bmp, true)
    }

    /**
     * Декод для скрабба/Play: заказ, устаревший ДО старта декода (поколение ушло за время ожидания в
     * очереди пула), пропускается за O(1) - FIFO не тратит потоки на промежуточные кадры, от которых
     * плейхед уже ушёл. Начавшийся декод доводится и отдаётся вызывающему даже при смене поколения:
     * публикацию отсекают билет слота и проверки вызывающего, а битмап в любом случае ложится в кэш.
     * generation < 0 - проверка поколения отключена.
     */
    fun loadScrub(file: File, generation: Long): Frame? {
        if (generation >= 0 && generation != loadGeneration.get()) return null
        val key = keyOf(file)
        if (key != null) lru.get(key)?.let { if (!it.isRecycled) return Frame(it, false) }
        if (generation >= 0 && generation != loadGeneration.get()) return null
        val bmp = importer.decodeImage(file).bitmap
        return if (remember(file, key, bmp)) Frame(bmp, false) else Frame(bmp, true)
    }

    /** Кладёт в кэш, только если файл не изменился за время декодирования (иначе картинка могла быть неполной). */
    private fun remember(file: File, key: CellCacheKey?, bmp: Bitmap): Boolean {
        if (key == null || keyOf(file) != key) return false
        if (!lru.put(key, bmp)) return false
        lru.removeIf { it.path == key.path && it != key }   // прежние версии файла больше не нужны
        return true
    }

    /** Файл перезаписан (сохранение кисти): все его версии выбрасываются из кэша. */
    fun invalidate(file: File) {
        val path = file.absolutePath
        lru.removeIf { it.path == path }
    }

    /** Есть ли актуальная версия файла в кэше. */
    fun has(file: File): Boolean = keyOf(file)?.let { lru.contains(it) } == true

    /**
     * Декодировать заранее [files] (не больше, чем помещается в бюджет). Уже закэшированные и уже стоящие
     * в очереди пропускаются; при смене проекта ([clear]) недоделанные задачи ничего не кладут.
     */
    fun prefetch(files: List<File>) {
        if (!prefetchEnabled || files.isEmpty()) {
            nextBatch.set(null)
            return
        }
        // 0.4.0: проверка файлов (isFile, время изменения, размер - обращения к диску) и декод - целиком на потоке
        // предзагрузки. Раньше проверка шла на UI-потоке для каждого файла на каждом кадре Play. Заказ «последний
        // главнее»: устаревший список (плейхед уже ушёл) не декодируется после нового.
        nextBatch.set(files)
        schedulePrefetch()
    }

    private fun schedulePrefetch() {
        if (!prefetchRunning.compareAndSet(false, true)) return
        try { prefetchExecutor.execute(::drainPrefetch) } catch (t: java.util.concurrent.RejectedExecutionException) { prefetchRunning.set(false) }
    }

    private fun drainPrefetch() {
        try {
            while (true) {
                val batch = nextBatch.getAndSet(null) ?: break
                val gen = generation
                var decoded = 0
                for (f in batch) {
                    if (gen != generation || nextBatch.get() != null || decoded >= MAX_QUEUED) break   // новый заказ главнее
                    val key = keyOf(f) ?: continue
                    if (lru.contains(key)) continue
                    try {
                        val bmp = importer.decodeImage(f).bitmap
                        decoded++
                        if (gen != generation || !remember(f, key, bmp)) bmp.recycle()   // никому не отдан - можно освободить
                    } catch (t: Throwable) {
                        Log.w("VT/Frames", "prefetch ${f.name} failed: ${t.message}")
                    }
                }
            }
        } finally {
            prefetchRunning.set(false)
            if (nextBatch.get() != null) schedulePrefetch()
        }
    }

    /** Глубина предзагрузки на слой для рисунков размера [width]x[height]. */
    fun prefetchDepth(width: Int, height: Int, layers: Int): Int =
        if (!prefetchEnabled) 0 else CellCachePolicy.prefetchDepth(CellCachePolicy.bitmapBytes(width, height), lru.budgetBytes, layers)

    /** onTrimMemory: бюджет уменьшается или кэш очищается; при возврате на передний план бюджет восстанавливается. */
    fun trim(level: Int) {
        if (level >= 10) { generation++; nextBatch.set(null) }
        lru.resize(CellCachePolicy.trimmedBudget(baseBudget, level))
    }

    fun restoreBudget() { if (lru.budgetBytes != baseBudget) lru.resize(baseBudget) }

    /** Смена/закрытие проекта. */
    fun clear() {
        generation++
        nextBatch.set(null)
        lru.clear()
        restoreBudget()
    }

    /** Доля показов рисунков из кэша, % (для панели метрик). */
    fun hitPercent(): Int {
        val h = lru.hits(); val total = h + lru.misses()
        return if (total == 0L) 0 else (h * 100 / total).toInt()
    }

    fun stats(): String = "cells ${lru.count()} (${lru.sizeBytes / (1024 * 1024)}/${lru.budgetBytes / (1024 * 1024)} MB), hit ${lru.hits()} miss ${lru.misses()}, threads $threads"

    fun shutdown() {
        generation++
        nextBatch.set(null)
        prefetchExecutor.shutdownNow()
        executor.shutdown()
        lru.clear()
    }

    // Этап 2: окно предзагрузки за один заказ больше (20+ cel-слоёв кадра); устаревший заказ по-прежнему
    // отменяет новый (drainPrefetch выходит, как только появился следующий batch).
    private companion object { const val MAX_QUEUED = 24 }
}
