package com.mysuccessai.voice

import java.time.*
import java.util.UUID
import org.json.*

data class Expense(val title:String,val amount:Long,val category:String,val day:LocalDate,
    val id:String=UUID.randomUUID().toString(),val bill:String="",val cycle:LocalDateTime?=null)
data class Bill(val title:String,val amount:Long,val due:LocalDateTime,val monthly:Boolean=false,
    val anchor:Int=due.dayOfMonth,val id:String=UUID.randomUUID().toString(),val paid:Boolean=false,
    val warned:Boolean=false,val notified:Boolean=false) {
    val alarm:LocalDateTime? get()=when {
        paid || notified -> null
        warned -> due
        else -> due.minusDays(1)
    }
    fun advance():Bill {
        if (!monthly) return copy(paid=true)
        val next=YearMonth.from(due).plusMonths(1)
        return copy(due=next.atDay(minOf(anchor,next.lengthOfMonth())).atTime(due.toLocalTime()),warned=false,notified=false)
    }
}
data class Household(val expenses:List<Expense> = emptyList(),val bills:List<Bill> = emptyList(),val budget:Long=0) {
    val alarm get()=bills.mapNotNull { it.alarm }.minOrNull()
    fun fire(now:LocalDateTime)=copy(bills=bills.map { b ->
        if(b.alarm?.let { it<=now }==true) b.copy(warned=true,notified=now>=b.due) else b
    })
    fun pay(b:Bill,day:LocalDate):Household {
        require(b in bills && !b.paid && b.amount>0 && expenses.none { it.bill==b.id && it.cycle==b.due })
        val entry=Expense(b.title,b.amount,"Bills",day,bill=b.id,cycle=b.due)
        return copy(expenses=listOf(entry)+expenses,bills=bills.map { if(it==b) it.advance() else it })
    }
    fun undo(entry:Expense):Household {
        require(entry in expenses)
        val linked=bills.find { it.id==entry.bill }
        if (linked==null) return copy(expenses=expenses-entry)
        require(expenses.first { it.bill==linked.id }==entry)
        val restored=linked.copy(due=requireNotNull(entry.cycle),paid=false,notified=false,warned=false)
        return copy(expenses=expenses-entry,bills=bills.map { if(it==linked) restored else it })
    }
    fun month(m:YearMonth)=expenses.filter { YearMonth.from(it.day)==m }
    fun summary(m:YearMonth):String {
        val list=month(m)
        val total=list.sumOf { it.amount }
        return buildString {
            appendLine("Spent · "+BusinessRules.money(total))
            if (budget>0) {
                appendLine("Monthly target · "+BusinessRules.money(budget))
                appendLine((if(total>budget) "Over budget · " else "Remaining · ")+BusinessRules.money(kotlin.math.abs(budget-total)))
            }
            list.groupBy { it.category }.mapValues { it.value.sumOf { e -> e.amount } }.toList()
                .sortedByDescending { it.second }.forEach { appendLine(it.first+" · "+BusinessRules.money(it.second)) }
        }
    }
}
object LifeRules {
    val categories=listOf("Groceries","Food","Transport","Education","Home","Health","Leisure","Other")
    fun expense(raw:String,day:LocalDate):Expense? {
        val match=Regex("""(?i)^(?:i spent|spent|add expense|record expense) (?:rupees )?([₹\d.,]+)(?: on| for)? (.+)$""").matchEntire(raw.trim()) ?: return null
        val title=match.groupValues[2].trim()
        val amount=BusinessRules.parse(match.groupValues[1]) ?: return null
        return Expense(title,amount,categories.firstOrNull { it.equals(title,true) } ?: "Other",day)
    }
    fun task(raw:String,now:LocalDateTime):Memory? {
        val m=Regex("""(?i)^add (family task|daily routine|personal appointment)(?: for (.+?) to)? (.+)$""").matchEntire(raw.trim()) ?: return null
        val owner=m.groupValues[2].ifBlank { if(m.groupValues[1].equals("family task",true)) "Family" else "" }
        val daily=m.groupValues[1].equals("daily routine",true)
        val entry=MemoryRules.capture("remind me to "+m.groupValues[3],now) ?: return null
        return entry.copy(owner=owner,repeat=if(daily) Repeat.DAILY else Repeat.ONCE)
    }
    fun encode(h:Household):String {
        val e=JSONArray()
        h.expenses.forEach { e.put(JSONArray(listOf(it.title,it.amount,it.category,it.day.toString(),it.id,it.bill,it.cycle?.toString().orEmpty()))) }
        val b=JSONArray()
        h.bills.forEach { b.put(JSONArray(listOf(it.title,it.amount,it.due.toString(),it.monthly,it.anchor,it.id,it.paid,it.warned,it.notified))) }
        return JSONObject().put("expenses",e).put("bills",b).put("budget",h.budget).toString()
    }
    fun decode(raw:String):Household {
        val o=JSONObject(raw)
        val e=o.getJSONArray("expenses")
        val b=o.getJSONArray("bills")
        return Household(List(e.length()) { i -> e.getJSONArray(i).let {
            Expense(it.getString(0),it.getLong(1),it.getString(2),LocalDate.parse(it.getString(3)),it.getString(4),
                it.getString(5),it.getString(6).takeIf { s -> s.isNotEmpty() }?.let(LocalDateTime::parse))
        } },List(b.length()) { i -> b.getJSONArray(i).let {
            Bill(it.getString(0),it.getLong(1),LocalDateTime.parse(it.getString(2)),it.getBoolean(3),it.getInt(4),
                it.getString(5),it.getBoolean(6),it.getBoolean(7),it.getBoolean(8))
        } },o.getLong("budget"))
    }
}
