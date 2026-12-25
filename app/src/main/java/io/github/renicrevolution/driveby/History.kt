package io.github.renicrevolution.driveby

data class Entry(val uri: String, val name: String, val size: Long?, val type: String)

fun historyView(newestFirst: List<Entry>, all: Boolean, query: String = ""): List<Entry> {
    if (!all) return newestFirst.take(10)
    if (query.isBlank()) return newestFirst
    return newestFirst.filter { it.name.contains(query.trim(), ignoreCase = true) }
}
