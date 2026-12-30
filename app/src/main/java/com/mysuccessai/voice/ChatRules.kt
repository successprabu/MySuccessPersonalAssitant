package com.mysuccessai.voice

internal data class ChatKey(val pkg:String,val user:Int,val shortcut:String,val title:String)
internal class AwayReplies {
    data class Rule(val chat:ChatKey,val reply:String,val since:Long,val started:Long)
    private val rules=linkedMapOf<ChatKey,Rule>()
    fun clear()=rules.clear()
    fun remove(chat:ChatKey)=rules.remove(chat)
    fun active(elapsed:Long):List<Rule> {
        rules.entries.removeAll { elapsed-it.value.started !in 0L until 3600000L }
        return rules.values.toList()
    }
    fun arm(rule:Rule):Boolean {
        active(rule.started)
        if(rule.chat.pkg !in setOf("com.whatsapp","com.whatsapp.w4b") ||
            rule.chat.shortcut.isBlank() || rule.chat.title.isBlank() || rule.reply.isBlank() ||
            rule.reply.length>500 || MessageRules.sensitive(rule.reply) || rules.size>=12 && rule.chat !in rules) return false
        rules[rule.chat]=rule
        return true
    }
    fun take(chat:ChatKey,time:Long,now:Long,elapsed:Long):String? {
        active(elapsed)
        val rule=rules[chat] ?: return null
        if(time<=rule.since || now-time !in 0L..120000L) return null
        return rules.remove(chat)?.reply
    }
}

internal object ChatRules {
    fun draft(words:String?):String?=words?.trim()?.takeIf {
        it.length in 1..2000 && it.lowercase().trimEnd('.','!','?') !in
            setOf("cancel","stop","stop listening","hey success","cancel message","ரத்து","வேண்டாம்","நிறுத்து")
    }
    fun sameTitle(expected:String,actual:String?)=expected.isNotBlank() &&
        expected.trim().equals(actual?.trim(),ignoreCase=true)
}
