package com.mysuccessai.voice

enum class Op { PLAY, PAUSE, NEXT, PREVIOUS, VOLUME, BRIGHTNESS, AUTO, MAP, BLUETOOTH, WIFI, BACK, RECENTS, HOME, UP, DOWN, TAP, SEARCH }
data class DeviceAction(val op: Op,val arg: String="")

object DeviceRules {
    val labels = setOf("search","home","library","subscriptions","shorts","explore","videos","playlists",
        "music","history","chats","updates","channels","photos","albums","inbox","favorites","favourites",
        "starred","saved","downloads","categories","trending","close","back","next","previous","play","pause",
        "full screen","exit full screen","captions","comments","notifications","profile","directions","தேடு","முகப்பு")
    private val amount = Regex("""(?:(?:set|change|reduce|increase|lower|raise|turn) )?(?:the )?(?:media |screen )?(volume|brightness)(?: level)?(?: to| at)? (\d{1,3}) ?(?:%|percent|per cent)?""")
    private val maps = Regex("""(?:navigate to|directions to|take me to|open google maps and navigate to) (.{1,120})""")
    private val app = Regex("""(?:open|launch|start|bring up|switch to|go to|show me) (?:the )?(.+?)(?: app| application)?""")
    fun appName(input:String):String? {
        val s=input.trim().lowercase().trimEnd('!','.',',','?')
        return app.matchEntire(s)?.groupValues?.get(1)
    }
    fun labelKey(input:String) = input.lowercase().replace(Regex("[^\\p{L}\\p{M}0-9]"),"")
    fun parse(text:String): DeviceAction? {
        ConversationRules.network(text)?.let { return DeviceAction(it) }
        val raw=text.trim().lowercase().trimEnd('.','!','?')
        val s=NaturalLanguage.normalize(text)
        if (raw=="go home") return DeviceAction(Op.HOME)
        if (!raw.startsWith("take me to ")) maps.matchEntire(s)?.let { return DeviceAction(Op.MAP,it.groupValues[1]) }
        amount.matchEntire(s)?.let {
            val op=if (it.groupValues[1]=="volume") Op.VOLUME else Op.BRIGHTNESS
            val n=it.groupValues[2].toInt()
            return if (n in (if (op==Op.VOLUME) 0 else 5)..100) DeviceAction(op,n.toString()) else null
        }
        Regex("""(?:tap|click|press) (?:on )?(.+)""").matchEntire(s)?.let {
            val label=it.groupValues[1]
            if (label in labels) return DeviceAction(Op.TAP,label)
        }
        return when(s) {
            "go back","back","previous screen","பின்னால் செல்" -> DeviceAction(Op.BACK)
            "recent apps","show recent apps","open recent apps","app switcher" -> DeviceAction(Op.RECENTS)
            "go home","close app","close this app","close current app","exit app","முகப்பு திரை" -> DeviceAction(Op.HOME)
            "scroll down","page down","கீழே போ" -> DeviceAction(Op.DOWN)
            "scroll up","page up","மேலே போ" -> DeviceAction(Op.UP)
            "play","play music","resume","resume music","resume playback","continue playing" -> DeviceAction(Op.PLAY)
            "pause","pause video","pause music","pause playback","pause the music","pause the video","பாடலை நிறுத்து" -> DeviceAction(Op.PAUSE)
            "next track","next song","skip song","next video","அடுத்த பாடல்" -> DeviceAction(Op.NEXT)
            "previous track","previous song","previous video","முந்தைய பாடல்" -> DeviceAction(Op.PREVIOUS)
            "auto brightness","automatic brightness","turn on auto brightness" -> DeviceAction(Op.AUTO)
            "bluetooth settings","open bluetooth","open bluetooth settings","turn on bluetooth","turn off bluetooth" -> DeviceAction(Op.BLUETOOTH)
            "wi-fi settings","wifi settings","open wifi settings","open wi-fi settings" -> DeviceAction(Op.WIFI)
            else -> null
        }
    }
    fun screen(text:String): DeviceAction? {
        val s=text.trim().trimEnd('.','!','?')
        Regex("""(?i)(?:search for|type in search|search) (.{1,100})""").matchEntire(s)?.let {
            val q=it.groupValues[1]
            if (!MessageRules.sensitive(q) && q.none(Char::isISOControl)) return DeviceAction(Op.SEARCH,q)
        }
        return parse(s)?.takeIf { it.op in setOf(Op.UP,Op.DOWN,Op.TAP,Op.BACK,Op.HOME,Op.RECENTS) }
    }
}
