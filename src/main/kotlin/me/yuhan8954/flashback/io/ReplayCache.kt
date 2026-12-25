package me.yuhan8954.flashback.io

/** Access-ordered, byte-weighted cache. Entries larger than the budget bypass it. */
internal class ReplayCache<T>(private val budget: Long) {
    private class Entry<T>(val value: T, val bytes: Long)
    private val entries = LinkedHashMap<Int, Entry<T>>(16, 0.75f, true)
    var bytes = 0L
        private set

    init {
        require(budget >= 0)
    }

    operator fun get(index: Int): T? = entries[index]?.value

    fun put(index: Int, value: T, weight: Long) {
        bytes -= entries.remove(index)?.bytes ?: 0L
        if (weight > budget) return
        val oldest = entries.values.iterator()
        while (bytes > budget - weight) {
            bytes -= oldest.next().bytes
            oldest.remove()
        }
        entries[index] = Entry(value, weight)
        bytes += weight
    }

    fun clear() {
        entries.clear()
        bytes = 0
    }
}
