package com.mysuccessai.voice

import android.content.Context
import java.time.*

data class Candidate(val item:Preview,val proposal:Proposal) {
    val source get() = item.source+" · "+item.title.take(80)
    val id get() = java.util.UUID.nameUUIDFromBytes(
        (item.key+"\n"+item.firstSeen+"\n"+item.body).toByteArray()).toString()
}

object Suggestions {
    fun candidate(p:Preview):Candidate? {
        if (p.dismissed) return null
        val text=p.subject+" "+p.body
        if (OfficeRules.sensitive(text)) return null
        val at=LocalDateTime.ofInstant(Instant.ofEpochMilli(p.firstSeen),ZoneId.systemDefault())
        return PlannerRules.detect(text,at)?.let { Candidate(p,it) }
    }
    fun rows(saved:List<Memory>):List<Candidate> {
        val ids=saved.map { it.id }.toSet()
        return (MailStore.rows()+MessageFeed.rows(InboxView.ALL)).sortedByDescending { it.time }
            .mapNotNull(::candidate).filterNot { it.id in ids }
            .sortedBy { it.proposal.date ?: LocalDate.MAX }
    }
    fun alert(ctx:Context,key:String) {
        val store=MemoryStore(ctx)
        if (!store.enabled(74)) return
        val item=(MailStore.rows()+MessageFeed.rows(InboxView.ALL)).firstOrNull { it.key==key } ?: return
        if (!item.alerted && candidate(item)!=null) {
            store.notifyReview(74)
            item.alerted=true
        }
    }
}
