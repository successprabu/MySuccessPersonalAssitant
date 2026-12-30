package com.mysuccessai.voice

/** Only explicit, complete call requests may reach contact confirmation. */
object WhatsAppCalls {
    private val brand=Regex("""(?<![\p{L}\p{M}])(?:what['’]?s? ?app|வாட்ஸ் ?அப்|வாட்ஸப்)(?![\p{L}\p{M}])""")
    private val prefix=Regex("""^(?:can you |could you |would you )?(?:please )?(?:make (?:a |an )?)?""")
    private val call="""(?:(video|audio|voice|வீடியோ|ஆடியோ) )?(?:call|dial|கால்)"""
    private val first=Regex("""(?:(?:open|launch|start|go to) (?:the )?)?whatsapp(?: app)?(?: (?:and then|and|then|to|ஓபன் பண்ணி|ஓபன் செய்து))? (?:make (?:a |an )?)?$call (?:to )?(.+)""")
    private val last=Regex("""$call (?:to )?(.+?) (?:on|via|using|through|with|in|over) whatsapp""")
    private val tamil=Regex("""(.+?)(?:க்கு| ku)? whatsapp $call(?: பண்ணு| பண்ணுங்க| pannu| pannunga)?""")
    private val invalid=Regex("""\b(?:do|not|never|no|cancel|then|and|call|whatsapp|video|audio|stop|don't|don’t)\b|வேண்டாம்""")
    fun mentions(text:String)=brand.containsMatchIn(text.lowercase())
    fun parse(raw:String):Command? {
        val s=brand.replace(raw.lowercase().trim().trimEnd('.', '!', '?', '।')
            .replace(Regex("""[\s,]+""")," ")
            .replaceFirst(Regex("^(?:hey success|ஹே சக்சஸ்|ஹே சக்ஸஸ்) "),""),"whatsapp")
            .replaceFirst(prefix,"").removeSuffix(" please")
        if(!s.contains("whatsapp")) return null
        val mixed=Regex("""whatsapp (?:la|ல|லே|இல்) (.+?)(?:க்கு| ku| க்கு)? (?:(video|audio|voice|வீடியோ|ஆடியோ) )?(call|கால்|message|மெசேஜ்|chat|சாட்) (pannu|pannunga|பண்ணு|பண்ணுங்க|anupu|anuppu|அனுப்பு|அனுப்புங்க)""").matchEntire(s)
        if(mixed!=null) {
            val (who,media,verb,end)=mixed.destructured
            val calling=verb in setOf("call","கால்")
            if(invalid.containsMatchIn(who) || Regex("""(?:^| )(?:vendam|venda|antha|don't|வேணாம்|வேண்டாம்|message|chat|கால்|மெசேஜ்)(?: |$)""").containsMatchIn(who)
                || (!calling && media.isNotEmpty()) || (calling && end !in setOf("pannu","pannunga","பண்ணு","பண்ணுங்க")))
                return Command.Hint("Say one WhatsApp contact and action.")
            val action=if(!calling) "chat with" else if(media in setOf("video","வீடியோ")) "video call" else "call"
            return parse("whatsapp $action $who")
        }
        val chat=Regex("""(?:(?:open|launch|start|go to) )?whatsapp(?: and then| and| then)? (?:open |start )?(?:a )?chat (?:with )?(.+)""").matchEntire(s)
            ?: Regex("""(?:open |start )?(?:a )?chat with (.+?) (?:on|in|via) whatsapp""").matchEntire(s)
        if(chat!=null) {
            val contact=chat.groupValues[1].trim()
            if(invalid.containsMatchIn(contact) || contact=="with" ||
                !contact.matches(Regex("""[\p{L}\p{M}][\p{L}\p{M}0-9 '-]{1,63}""")))
                return Command.Hint("Say Open WhatsApp and chat with one contact.")
            return Command.Person(contact,true,Command.WhatsApp.CHAT)
        }
        val front=first.matchEntire(s) ?: last.matchEntire(s)
        val back=if(front==null) tamil.matchEntire(s) else null
        val name=(front?.groupValues?.get(2) ?: back?.groupValues?.get(1))?.trim()
        val mode=front?.groupValues?.get(1) ?: back?.groupValues?.get(2)
        if(name==null) {
            if(!Regex("""^(?:(?:open|launch|start) )?whatsapp (?:and |then )?(?:audio |video |voice )?(?:call|dial|கால்)\b|^(?:video |audio |voice )?(?:call|dial) .*whatsapp""").containsMatchIn(s)) return null
        }
        if(name==null || invalid.containsMatchIn(name) || !name.matches(Regex("""[\p{L}\p{M}][\p{L}\p{M}0-9 '-]{1,63}""")))
            return Command.Hint("Say WhatsApp call followed by one contact name.")
        return Command.Person(name,true,if(mode=="video" || mode=="வீடியோ") Command.WhatsApp.VIDEO else Command.WhatsApp.AUDIO)
    }
}
