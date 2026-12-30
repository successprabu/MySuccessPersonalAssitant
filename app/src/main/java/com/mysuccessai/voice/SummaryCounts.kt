package com.mysuccessai.voice

/** Omit empty categories before joining so visual and spoken summaries agree. */
internal fun summaryCounts(vararg counts: Pair<String, Int>) =
    counts.filter { it.second > 0 }.joinToString(" • ") { (label, count) -> "$label: $count" }

internal fun menuCount(label: String, count: Int, suffix: String = "") =
    if (count > 0) "$label  ·  $count$suffix" else label
