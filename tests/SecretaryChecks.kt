package com.mysuccessai.voice

import java.time.LocalDateTime

fun main() {
    val r=SecretaryRules
    check(r.route("Prepare for my next meeting?")==Desk.NEXT)
    check(r.route("அடுத்த கூட்டம்")==Desk.NEXT)
    check(r.route("Executive briefing")==Desk.BRIEF)
    check(r.route("Review follow-ups")==Desk.FOLLOW)
    check(r.route("Summarize document")==Desk.DOCUMENTS)
    check(r.route("prioritize my emails")==Desk.EMAIL)
    check(r.route("do not draft an email")==null)
    check(r.route("ask my files executive briefing")==null)
    val now=LocalDateTime.of(2027,1,2,9,0)
    check(r.followTime("quotation tomorrow at 3 pm",now)==now.plusDays(1).withHour(15))
    check(r.followTime("proposal tomorrow",now)==now.plusDays(1))
    check(r.followTime("proposal today at 7 am",now)==null)
    check(r.followRequest.matches("Follow up on the quotation Friday"))
    val task=Memory("Quotation",Kind.TASK,followUp=true)
    check(MemoryRules.decode(MemoryRules.encode(listOf(task))).single().copy(text="New name").followUp)
    val due=r.priority("Please respond tomorrow at 3 pm",now.minusDays(1),now)
    check(due.order==0 && due.due==now.withHour(15))
    check(r.priority("Please respond tomorrow at 3 pm",now,now).order==1)
    check(r.priority("Interview invitation",now,now).order==2)
    check(r.priority("FYI",now,now).order==4)
    val focus=Meeting(50,100,"Team",false)
    val overlap=Meeting(90,120,"Review",false)
    val all=listOf(focus,overlap,Meeting(100,120,"Separate",false),Meeting(10,150,"Holiday",true),Meeting(1,50,"Past",false))
    check(r.conflicts(focus,all)==listOf(overlap))
    check(r.upcoming(all,60).first()==focus && r.upcoming(all,100).size==2)
    val text="Overview. Please approve the budget.\nSend the quote by Friday.\nSend the quote by Friday."
    val summary=r.digest(text)
    check(summary.actions.size==2 && summary.highlights.all { it in text })
    check(r.digest("   ").highlights.isEmpty())
    check(r.related("Acme weekly sync","Follow up on ACME quote"))
    check(!r.related("Weekly team meeting","Team meeting notes"))
    check(r.topic("Re: Fwd: Budget\nreview")=="Budget review")
    check(r.draft("Quote",1).contains("Quote"))
    println("Secretary routes, deadline priorities, conflicts, extracts, relevance and drafting passed")
}
