package dev.tuner.app.core.telemetry

/**
 * Thread-safe fixed-capacity timestamped ring buffer with window slicing and downsampling.
 */
class RingBuffer<T : Sample>(val capacity: Int) {
    private val lock = Any()
    private val items = ArrayDeque<T>(capacity.coerceAtLeast(1))

    @Volatile
    var version: Long = 0L
        private set

    fun add(sample: T) {
        synchronized(lock) {
            if (items.size >= capacity) {
                items.removeFirst()
            }
            items.addLast(sample)
            version++
        }
    }

    fun clear() {
        synchronized(lock) {
            items.clear()
            version++
        }
    }

    val size: Int
        get() = synchronized(lock) { items.size }

    val latest: T?
        get() = synchronized(lock) { items.lastOrNull() }

    fun snapshot(): List<T> = synchronized(lock) { items.toList() }

    fun window(startTs: Long, endTs: Long): List<T> = synchronized(lock) {
        items.filter { it.ts in startTs..endTs }
    }

    fun downsample(source: List<T>, maxPoints: Int): List<T> {
        if (maxPoints <= 0 || source.size <= maxPoints) return source
        val step = (source.size - 1).toDouble() / (maxPoints - 1).coerceAtLeast(1)
        return List(maxPoints) { idx ->
            val srcIdx = (idx * step).toInt().coerceIn(0, source.lastIndex)
            source[srcIdx]
        }
    }
}
