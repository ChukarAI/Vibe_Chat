package com.vibelocal.app.core

/**
 * Applies the user's saved model-picker order.
 *
 * Saved paths that still exist come first, in the exact order the
 * user dropped them. Models discovered later keep the repository's
 * order after them, so adding a file never reshuffles an order the
 * user already arranged. Duplicate saved paths are ignored after
 * their first occurrence.
 */
fun <T> orderBySavedModelPaths(
    items: List<T>,
    savedPaths: List<String>,
    pathOf: (T) -> String,
): List<T> {
    if (items.size < 2 || savedPaths.isEmpty()) return items
    val byPath = items.associateBy(pathOf)
    val ordered = ArrayList<T>(items.size)
    val used = HashSet<String>(items.size)
    for (path in savedPaths) {
        val item = byPath[path] ?: continue
        if (used.add(path)) ordered += item
    }
    for (item in items) {
        if (used.add(pathOf(item))) ordered += item
    }
    return ordered
}

/** Moves one path to [targetIndex], clamped to the list. */
fun moveModelPath(
    paths: List<String>,
    path: String,
    targetIndex: Int,
): List<String> {
    val from = paths.indexOf(path)
    if (from < 0 || paths.size < 2) return paths
    val to = targetIndex.coerceIn(paths.indices)
    if (from == to) return paths
    return paths.toMutableList().apply {
        removeAt(from)
        add(to, path)
    }
}
