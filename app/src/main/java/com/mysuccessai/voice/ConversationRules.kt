package com.mysuccessai.voice

object ConversationRules {
    private val separators=Regex("""[\s\p{Pd}\u00ad.,!?]+""")
    private val settings=Regex("""(?:(?:open|show|launch|goto|bringup|turnon|turnoff)(?:me)?(?:the)?)?(?:my|phone)?(bluetooth|bluethoot|blutooth|wifi|wify|wirelessnetwork|ப்ளூடூத்|புளூடூத்|வைஃபை)(?:settings?|settingpage|options|menu|செட்டிங்ஸ்|அமைப்புகள்)?(?:open|திற)?""")
    fun network(input:String):Op? {
        val s=NaturalLanguage.normalize(input).replace(separators,"")
        val word=settings.matchEntire(s)?.groupValues?.get(1) ?: return null
        return if (word.startsWith("w") || word.startsWith("வை")) Op.WIFI else Op.BLUETOOTH
    }
    fun recover(primary:String,others:List<String>):String {
        if (network(primary)!=null) return primary
        val token=NaturalLanguage.normalize(primary).replace(separators,"")
        if (!token.matches(Regex("""(?:open|show|launch)?(?:the)?(?:blue|blu|wifi|wi|bluetoo|bluetoot|bluetooth|wif|wify|settings?)(?:set|sett|setti|seting|setings)?"""))) return primary
        val matches=others.mapNotNull(::network).distinct()
        return when(matches.singleOrNull()) {
            Op.BLUETOOTH -> "Open Bluetooth settings"
            Op.WIFI -> "Open Wi-Fi settings"
            else -> primary
        }
    }
    fun clippedCall(partial:String,final:String):Boolean {
        val before=NaturalLanguage.normalize(partial)
        val after=NaturalLanguage.normalize(final)
        if (!after.startsWith("call ") && !after.startsWith("dial ")) return false
        return before.startsWith("$after ") || before.startsWith("do not $after") ||
            before.startsWith("don't $after") || before.startsWith("never $after")
    }
    fun fragment(s:String) = s in setOf("open","call","dial","launch","show","read","send","reply to",
        "go to","open the","play","set","turn","turn on","turn off","open blue","open wi","கால்","திற")
    private val alias=Regex("""(?i)(?:remember (?:that )?|learn )?(.{2,60}?) (?:means|sounds like|is another name for) (.{2,64})""")
    private val relation=Regex("""(?i)(?:remember (?:that )?)?(.{2,64}) is my (wife|husband|mother|father|son|daughter|brother|sister|manager|doctor|boss)""")
    private val reverse=Regex("""(?i)(?:remember (?:that )?)?my (wife|husband|mother|father|son|daughter|brother|sister|manager|doctor|boss) is (.{2,64})""")
    private val person=Regex("""[\p{L}\p{M}][\p{L}\p{M} .'-]{1,63}""")
    fun mapping(raw:String):Pair<String,String>? {
        val text=raw.trim().trimEnd('.','!','?')
        val a=alias.matchEntire(text)
        val r=relation.matchEntire(text)
        val b=reverse.matchEntire(text)
        val pair=when {
            a!=null -> a.groupValues[1] to a.groupValues[2]
            r!=null -> "my "+r.groupValues[2] to r.groupValues[1]
            b!=null -> "my "+b.groupValues[1] to b.groupValues[2]
            else -> return null
        }
        return pair.takeIf { person.matches(it.first) && person.matches(it.second) && !it.first.equals(it.second,true) }
    }
    fun named(s:String):Pair<String,String>? {
        val m=Regex("""(?:read|show|check)(?: my)?(?: latest| last| unread)? (whatsapp|whats app|sms|text|email|emails|mail|gmail|messages?)(?: messages?)? from (.{2,70})""").matchEntire(s) ?: return null
        return m.groupValues[1] to m.groupValues[2]
    }
    fun sender(title:String,query:String):Boolean {
        val words=Regex("""[^\p{L}\p{M}\d]+""")
        fun clean(s:String)=s.lowercase().replace(words," ").trim()
        val needle=clean(query)
        return needle.length>=2 && " $needle " in " "+clean(title)+" "
    }
    fun replyDelay(s:String):Long? {
        val m=Regex("""remind me to reply(?: to (?:this|it|this message))? (?:in|after) (\d{1,3}) (minutes?|hours?)""").matchEntire(s) ?: return null
        return (m.groupValues[1].toLong()*if (m.groupValues[2].startsWith("hour")) 60 else 1).takeIf { it in 1..10080 }
    }
}
