package com.mysuccessai.voice

import java.time.LocalDateTime

fun main() {
    val t=LocalDateTime.of(2026,12,30,8,15)
    val h=PersonalChoices("""[["","today"],["mercy","Mercy Prabhu"]]""")
    check(h.frequent()==listOf("Mercy Prabhu"))
    check(h.preferred("Mercy Prabhu")==null)
    repeat(2) { h.add("Messi Prabu","Mercy Prabhu","WhatsApp video call",t) }
    check(h.preferred("mercy prabhu")=="WhatsApp video call")
    val person=h.entries().first()
    check("messi prabu" in h.corrections(person))
    repeat(2) { h.add("Mercy Prabhu","Mercy Prabhu","Phone",t) }
    check(h.preferred(person.name)==null)
    h.add("123456789","123456789","Phone",t)
    check(!h.encode().contains("123456789"))
    repeat(3) { h.add("","Maps","maps.pkg",t,true) }
    check(h.frequentApp()?.name=="Maps")
    check(h.routine(t,emptyList())==null)
    h.add("","Maps","maps.pkg",t.minusDays(1),true)
    val copy=PersonalChoices(h.encode())
    check(copy.routine(t,emptyList())?.method=="maps.pkg")
    check(copy.routine(t.plusHours(7),emptyList())==null)
    check(copy.routine(t.plusDays(31),emptyList())==null)
    check(copy.tools(emptyList())==null)
    copy.forget(person)
    check(copy.frequent().isEmpty() && copy.frequentApp()!=null)
    copy.forget(copy.frequentApp()!!)
    check(copy.frequentApp()==null)
    repeat(2) { copy.add("","today","",t.minusDays(it.toLong())) }
    check(copy.routine(t,listOf("today"))==null)
    check(copy.routine(t,emptyList())?.name=="today")
    check(copy.rank("Mer",emptyList()).isEmpty())
    println("Phase 29 personal learning checks passed")
}
