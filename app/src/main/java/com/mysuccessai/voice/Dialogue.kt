package com.mysuccessai.voice

/** Parse only the answer to a live question. Revisions always require another review. */
object Dialogue {
    enum class Route(val kind:Command.WhatsApp?) {
        PHONE(null), AUDIO(Command.WhatsApp.AUDIO), VIDEO(Command.WhatsApp.VIDEO), CHAT(Command.WhatsApp.CHAT)
    }
    fun clean(text:String)=text.lowercase().trim().trimEnd('.','!','?').replace(Regex("""[\s,]+""")," ")
        .removePrefix("hey success ").removeSuffix(" please")
    fun cancel(text:String)=clean(text) in setOf("no","no thanks","cancel","cancel it","stop","never mind","nevermind","forget it","இல்லை","வேண்டாம்","ரத்து","vendam")
    fun repeat(text:String)=clean(text) in setOf("repeat","repeat that","say that again","again","மறுபடியும் சொல்லு","திரும்ப சொல்லு")
    private val name=Regex("""[\p{L}\p{M}][\p{L}\p{M} .'-]{1,62}""")
    private val reserved=Regex("""(?:^| )(?:it|her|him|them|that|this|me|yes|no|not|never|don't|cancel|stop|instead|actually|and|then|or|send|message|open|call|dial|whats ?app|video|audio|chat|one|two|three|first|second|third|confirm|okay|வேண்டாம்|இல்லை|ஆம்|கால்|ரத்து|vendam)(?: |$)""")
    fun contact(raw:String):String?=clean(raw).removePrefix("call ").takeIf {
        name.matches(it) && !reserved.containsMatchIn(it) && !cancel(it) && !repeat(it)
    }
    fun correction(raw:String):String? {
        val s=clean(raw)
        val prefix=listOf("no i meant ","no i mean ","i meant ","i mean ","actually call ","call ","no ","instead call ","இல்லை ").firstOrNull { s.startsWith(it) }
        return if(prefix==null) null else contact(s.removePrefix(prefix).removeSuffix(" instead"))
    }
    fun route(raw:String):Route? {
        val s=clean(raw).replace("whats app","whatsapp")
            .removePrefix("yes but ").removePrefix("no ").removePrefix("actually ")
            .removePrefix("instead ").removeSuffix(" instead")
            .removePrefix("make it ").removePrefix("switch to ").removePrefix("use ")
            .removePrefix("a ").removePrefix("an ")
        return when(s) {
            "whatsapp video call","video call","video call her","video call him","video call on whatsapp","வீடியோ கால்","video call pannu" -> Route.VIDEO
            "whatsapp","whatsapp call","whatsapp audio call","whatsapp voice call","audio call","call her on whatsapp","call him on whatsapp","வாட்ஸ்அப் கால்" -> Route.AUDIO
            "whatsapp chat","chat","chat with her","chat with him","message her","message him","send her a message","send him a message","message pannu" -> Route.CHAT
            "normal call","phone call","regular call","sim call","call her","call him" -> Route.PHONE
            else -> null
        }
    }
    fun missing(raw:String):Route?=when(clean(raw)) {
        "call","dial","கால்","make a call" -> Route.PHONE
        "whatsapp call","whatsapp audio call","whats app call" -> Route.AUDIO
        "whatsapp video call","whats app video call","video call" -> Route.VIDEO
        "whatsapp chat","open whatsapp and chat","open whatsapp and chat with","whatsapp message" -> Route.CHAT
        else -> null
    }
    fun clippedApproval(partial:String,final:String):Boolean {
        val before=clean(partial)
        val after=clean(final)
        return (ContactMatch.selection(after,1)!=null || after in setOf("two","three","second","third","2","3")) &&
            (before.startsWith("$after ") && before !in setOf("yes please","yes call","first one","second one","third one") ||
                before.startsWith("no ") || before.startsWith("cancel "))
    }
    fun choice(raw:String,labels:List<String>):Int? {
        val s=clean(raw).removePrefix("the ")
        if(s in setOf("that one","this one","yes that one","அதுதான்")) return if(labels.size==1) 0 else null
        val ordinal=s.removeSuffix(" one")
        return ContactMatch.selection(ordinal,labels.size)
            ?: labels.indices.singleOrNull { clean(labels[it])==s && contact(s)!=null }
    }
}
