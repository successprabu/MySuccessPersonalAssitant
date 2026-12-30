package com.mysuccessai.voice

internal data class ChatKey(val pkg:String,val user:Int,val shortcut:String,val title:String)
internal class AwayReplies {
    data class Rule(val chat:ChatKey,val reply:String,val since:Long) {
        val seen=mutableSetOf<Pair<Long,String>>()
        val recent=mutableListOf<Long>()
    }
    private val rules=linkedMapOf<ChatKey,Rule>()
    fun clear()=rules.clear()
    fun remove(chat:ChatKey)=rules.remove(chat)
    fun active()=rules.values.toList()
    fun arm(rule:Rule):Boolean {
        if(rule.chat.pkg !in setOf("com.whatsapp","com.whatsapp.w4b") ||
            rule.chat.shortcut.isBlank() || rule.chat.title.isBlank() || rule.reply.isBlank() ||
            rule.reply.length>500 || MessageRules.sensitive(rule.reply) || rules.size>=12 && rule.chat !in rules) return false
        rules[rule.chat]=rule.copy()
        return true
    }
    fun take(chat:ChatKey,time:Long,now:Long,elapsed:Long,sender:String):String? {
        val rule=rules[chat] ?: return null
        if(time<=rule.since || now-time !in 0L..120000L) return null
        if(sender.isBlank()) return null
        rule.seen.removeAll { now-it.first>120000L }
        if(!rule.seen.add(time to sender)) return null
        // Limit runaway exchanges with another automated account.
        rule.recent.removeAll { elapsed-it>=30000L }
        if(rule.recent.size>=6) return null
        rule.recent.add(elapsed)
        return rule.reply
    }
}

internal object ChatRules {
    fun confirmSend(words:String?)=words?.trim()?.lowercase()?.trimEnd('.','!') in
        setOf("send message","send it","send now","அனுப்பு","செய்தியை அனுப்பு")
    fun draft(words:String?):String?=words?.trim()?.takeIf {
        it.length in 1..2000 && it.lowercase().trimEnd('.','!','?') !in
            setOf("cancel","stop","stop listening","hey success","cancel message","ரத்து","வேண்டாம்","நிறுத்து")
    }
    fun sameTitle(expected:String,actual:String?)=expected.isNotBlank() &&
        expected.trim().equals(actual?.trim(),ignoreCase=true)
}
