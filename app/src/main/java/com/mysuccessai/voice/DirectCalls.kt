package com.mysuccessai.voice

object DirectCalls {
    private val spaces = Regex(" +")
    private val formatting = Regex("[() .-]")
    private val standard = Regex("[+]?[0-9]{7,15}")
    fun destination(command: Command.Person, matches: List<Pair<String,String>>): String? {
        if (command.whatsapp!=null || !command.call || matches.size != 1 || command.name.none { it.isLetter() }) return null
        val (saved, number) = matches.single()
        if (!saved.trim().replace(spaces," ").equals(command.name.trim(),true)) return null
        return number.replace(formatting,"").takeIf { standard.matches(it) }
    }
}
