package com.mysuccessai.voice

import java.time.*

fun main() {
    val now=LocalDateTime.of(2028,1,31,9,0)
    val day=now.toLocalDate()
    val rent=Bill("Rent",123456,now,true)
    val h=Household(bills=listOf(rent),budget=125000)
    check(h.alarm==now.minusDays(1))
    check(h.fire(now.minusDays(1)).alarm==now)
    check(h.fire(now).alarm==null)
    check(h.fire(now).fire(now)==h.fire(now))
    val paid=h.pay(rent,day)
    check(paid.expenses.single().amount==123456L)
    check(paid.summary(YearMonth.from(day)).contains("Remaining · ₹15.44"))
    check(paid.month(YearMonth.from(day).plusMonths(1)).isEmpty())
    val feb=paid.bills.single()
    check(feb.due.dayOfMonth==29 && feb.advance().due.dayOfMonth==31)
    check(rent.copy(due=now.minusYears(1)).advance().due.dayOfMonth==28)
    check(runCatching { paid.pay(rent,day) }.isFailure)
    val twice=paid.pay(feb,day.plusMonths(1))
    check(runCatching { twice.undo(paid.expenses.single()) }.isFailure)
    check(twice.undo(twice.expenses.first())==paid)
    check(paid.undo(paid.expenses.single())==h)
    val once=rent.copy(monthly=false)
    val closed=Household(bills=listOf(once)).pay(once,day)
    check(closed.alarm==null && closed.bills.single().paid)
    check(LifeRules.decode(LifeRules.encode(twice))==twice)
    val e=LifeRules.expense("I spent 1,250.25 on groceries",day)!!
    check(e.amount==125025L && e.category=="Groceries")
    check(h.copy(expenses=listOf(e)).summary(YearMonth.from(day)).contains("Over budget · ₹0.25"))
    check(LifeRules.expense("Do not record expense 55 for food",day)==null)
    val task=LifeRules.task("Add family task for Alex to collect books tomorrow at 5 pm",now)!!
    check(task.owner=="Alex" && task.due==now.plusDays(1).withHour(17))
    check(MemoryRules.decode(MemoryRules.encode(listOf(task))).single()==task)
    check(LifeRules.task("Add daily routine walk at 7 am",now)?.repeat==Repeat.DAILY)
    println("Life checks passed · local ownership, recurring reminders, monthly dates, budgets, payment reversal and storage")
}
