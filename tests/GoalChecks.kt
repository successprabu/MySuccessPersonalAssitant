package com.mysuccessai.voice

import java.time.LocalDateTime

fun main() {
    val now=LocalDateTime.of(2026,12,29,9,0)
    val goal=GoalRules.parse("Delegate prepare a quotation then confirm pricing Friday at 3 pm",now)!!
    check(goal.due==LocalDateTime.of(2027,1,1,15,0))
    check(goal.steps==listOf("prepare a quotation","confirm pricing"))
    check(goal.advance().progress==50 && goal.advance().advance().closed)
    check(goal.copy(stage=Stage.CANCEL).alarm==null)
    check(goal.copy(notified=true).alarm==null)
    check(GoalRules.parse("Follow up on quote tomorrow",now)==null)
    check(GoalRules.parse("do not delegate sending",now)==null)
    val g=GoalRules.parse("Follow up on this quotation Friday if nobody replies.",now)!!.copy(link=Link("aa","bb"))
    check(g.conditional && g.title=="this quotation")
    check(runCatching { g.advance() }.isFailure)
    val clean="""{"thread":"aa","anchor":"bb","incoming":0,"sent":0}"""
    val draft=g.checked(clean)
    check(draft.stage==Stage.APPROVE && draft.draft.isNotBlank())
    check(draft.copy(draft="My revision").checked(clean).draft=="My revision")
    check(draft.checked(clean.replace("0","1")).stage==Stage.BLOCKED)
    check(runCatching { draft.copy(stage=Stage.HANDOFF).checked(clean) }.isFailure)
    check(runCatching { draft.checked(clean.replace("bb","cc")) }.isFailure)
    check(runCatching { draft.checked("{}") }.isFailure)
    check(runCatching { Link("../unread","abc") }.isFailure)
    check(GoalRules.decode(GoalRules.encode(listOf(goal,draft)))==listOf(goal,draft))
    println("Goal routing, deadlines, progress, encrypted payload round trip and reply gates passed")
}
