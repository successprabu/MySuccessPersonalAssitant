package com.mysuccessai.voice

internal object HomeProfile {
    val tools = linkedMapOf(
        "today" to "My day", "flows" to "Workflows", "memory" to "Memory",
        "local" to "On this phone", "desk" to "Executive secretary",
        "goals" to "Goals", "life" to "Personal life", "business" to "Business"
    )
    fun pins(first: String?, second: String?) =
        (listOfNotNull(first, second).filter { it in tools } + tools.keys).distinct().take(2)

    fun greeting(hour: Int, tamil: Boolean, name: String?) =
        (if (tamil) "வணக்கம்" else when(hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }) + name?.trim()?.takeIf { it.isNotEmpty() }?.let { ", $it" }.orEmpty()
}
