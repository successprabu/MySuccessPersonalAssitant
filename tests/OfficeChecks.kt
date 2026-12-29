package com.mysuccessai.voice

import java.time.*

fun main() {
    check(OfficeRules.task("Read my emails") == OfficeTask.INBOX)
    check(OfficeRules.task("இன்றைய கூட்டங்கள்") == OfficeTask.AGENDA)
    check(OfficeRules.task("Interview invitations") == OfficeTask.INTERVIEWS)
    check(OfficeRules.task("pending follow-ups") == OfficeTask.FOLLOWUPS)
    check(OfficeRules.task("create event") == OfficeTask.CREATE)
    check(OfficeRules.task("do not create event") == null)
    check(OfficeRules.priority("Action required"))
    check(OfficeRules.priority("Technical round"))
    check(OfficeRules.interview("நேர்காணல்"))
    check(!OfficeRules.priority("Weekend newsletter"))
    for (dateText in listOf("2026-12-29","29/12/2026","December 29, 2026","29 December 2026")) {
        val mail = "Interview on $dateText"
        check(!OfficeRules.sensitive(mail))
        check(OfficeRules.sensitive("OTP 4321 on $dateText"))
        check(MessageRules.payload("test",WritingTask.SUMMARY,mail,false,true).contains("Interview"))
    }
    val rows = MailImport.parse("""[
      {"id":"one","sender":"Test","address":"test@example.org","subject":"Interview","text":"At 10:30","time":10},
      {"id":"two","sender":"Example","subject":"Receipt","text":"OTP 123456","time":11},
      {"id":"three","sender":"Team","address":"unsafe@example.org?bcc=oops","subject":"Hello","text":"Hi","time":12}]""")
    check(rows.size == 2 && rows[0].address == "test@example.org" && rows.last().address.isEmpty())
    check(rows.first().body == "Interview\nAt 10:30")
    check(MailImport.parse("[]").isEmpty())
    val date = LocalDate.of(2026,3,8)
    for (zone in listOf("Asia/Kolkata","America/New_York","Pacific/Auckland").map { ZoneId.of(it) }) {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val stop = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val utc = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val events = listOf(
          Meeting(stop,stop+1,"tomorrow",false), Meeting(start-10,start,"yesterday",false),
          Meeting(start-10,start+10,"overnight",false), Meeting(start+10,start+100,"session",false),
          Meeting(utc,utc+86400000,"holiday",true), Meeting(utc-86400000,utc,"old",true))
        check(OfficeRules.today(events,date,zone).map { it.title } == listOf("holiday","overnight","session"))
    }
    println("Mail, follow-up routing, import validation and calendar boundary checks passed")
}
