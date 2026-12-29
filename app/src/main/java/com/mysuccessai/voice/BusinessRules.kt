package com.mysuccessai.voice

import org.json.*
import java.time.*
import java.util.UUID
import java.math.BigDecimal

enum class SalesStage(val label:String) {
    ENQUIRY("Enquiry"), QUOTED("Quoted"), WON("Accepted"), LOST("Lost")
}
data class Client(val name:String,val phone:String="",val email:String="",val notes:String="",
                  val id:String=UUID.randomUUID().toString(),val created:LocalDate=LocalDate.now())
data class CollectionEntry(val amount:Long,val ref:String,val day:LocalDate=LocalDate.now(),val void:Boolean=false)
data class Sale(val customer:String,val title:String,val details:String="",val id:String=UUID.randomUUID().toString(),
    val stage:SalesStage=SalesStage.ENQUIRY,val amount:Long=0,val created:LocalDate=LocalDate.now(),
    val payments:List<CollectionEntry> = emptyList(),val follow:LocalDateTime?=null,val due:LocalDateTime?=null,
    val followSent:Boolean=false,val dueSent:Boolean=false,val history:List<String> = emptyList(),
    val accepted:LocalDate?=null) {
    val number get()="Q-"+id.take(8).uppercase()
    val paid get()=payments.filterNot { it.void }.sumOf { it.amount }
    val balance get()=if(stage==SalesStage.WON) amount-paid else 0L
    val status get()=when {
        stage!=SalesStage.WON -> stage.label
        balance==0L -> "Paid"
        paid>0 -> "Part paid"
        else -> "Payment pending"
    }
    val alarm get()=listOfNotNull(follow.takeUnless { followSent },due.takeUnless { dueSent || balance==0L }).minOrNull()
    fun log(action:String)=copy(history=(listOf(LocalDateTime.now().withSecond(0).withNano(0).toString().replace('T',' ')+" · "+action)+history).take(50))
    fun transition(target:SalesStage):Sale {
        require(payments.none { !it.void })
        require(target in setOf(SalesStage.ENQUIRY,SalesStage.LOST) || amount>0)
        return copy(stage=target,due=null,dueSent=false,accepted=if(target==SalesStage.WON) LocalDate.now() else null,
            follow=if(target==SalesStage.LOST) null else follow).log(target.label)
    }
    fun receive(entry:CollectionEntry):Sale {
        require(!entry.void && entry.amount in 1..balance)
        require(entry.ref.isBlank() || payments.none { !it.void && it.ref.equals(entry.ref,true) })
        return copy(payments=payments+entry).log("Received "+BusinessRules.money(entry.amount))
    }
    fun reverse(i:Int):Sale {
        require(!payments[i].void)
        return copy(payments=payments.mapIndexed { j,p -> if(j==i) p.copy(void=true) else p },dueSent=false)
            .log("Voided "+BusinessRules.money(payments[i].amount))
    }
    fun fire(now:LocalDateTime)=copy(followSent=followSent || (follow!=null && follow<=now),
        dueSent=dueSent || (balance>0 && due!=null && due<=now))
}
data class Book(val clients:List<Client> = emptyList(),val sales:List<Sale> = emptyList()) {
    fun client(s:Sale)=clients.first { it.id==s.customer }
    val alarm get()=sales.mapNotNull { it.alarm }.minOrNull()
    fun fire(now:LocalDateTime)=copy(sales=sales.map { it.fire(now) })
    fun report(now:LocalDateTime):String {
        val day=now.toLocalDate()
        val quotes=sales.filter { it.stage==SalesStage.QUOTED }
        val paid=sales.sumOf { s -> s.payments.filter { !it.void && it.day==day }.sumOf { it.amount } }
        val late=sales.filter { it.balance>0 && it.due!=null && it.due<=now }
        val follow=sales.filter { it.follow!=null && it.follow.toLocalDate()<=day }.sortedBy { it.follow }
        return buildString {
            appendLine("Today · $day")
            appendLine("New customers · "+clients.count { it.created==day })
            appendLine("New sales records · "+sales.count { it.created==day })
            appendLine("Accepted today · "+BusinessRules.money(sales.filter { it.accepted==day }.sumOf { it.amount }))
            appendLine("Collected today · "+BusinessRules.money(paid))
            appendLine("\nCurrent pipeline")
            appendLine("Enquiries · "+sales.count { it.stage==SalesStage.ENQUIRY })
            appendLine("Open quotes · "+quotes.size+" · "+BusinessRules.money(quotes.sumOf { it.amount }))
            appendLine("Outstanding · "+BusinessRules.money(sales.sumOf { it.balance }))
            appendLine("Due now or overdue · "+BusinessRules.money(late.sumOf { it.balance }))
            late.sortedBy { it.due }.take(5).forEach { appendLine(client(it).name+" · "+it.title+" · "+BusinessRules.money(it.balance)) }
            appendLine("\nFollow-ups through today · "+follow.size)
            follow.take(5).forEach { appendLine(client(it).name+" · "+it.title) }
        }
    }
}
data class ClientRequest(val type:String,val name:String,val amount:Long?=null)
object BusinessRules {
    fun request(raw:String):ClientRequest? {
        val text=raw.trim().trimEnd('.','?','!')
        val payment=Regex("""(?i)^record payment(?: of (?:rupees )?([₹\d.,]+))? from (.+)$""").matchEntire(text)
        if (payment!=null) {
            val amount=payment.groupValues[1]
            val value=if (amount.isBlank()) null else parse(amount) ?: return null
            return ClientRequest("payment",payment.groupValues[2].trim(),value)
        }
        val match=Regex("""(?i)^(?:new|add|create) (quotation|enquiry|inquiry) for (.+)$""").matchEntire(text) ?: return null
        return ClientRequest(match.groupValues[1].lowercase(),match.groupValues[2].trim())
    }
    fun money(paise:Long)="₹"+BigDecimal.valueOf(paise,2).toPlainString()
    fun parse(raw:String):Long? {
        val s=raw.trim().removePrefix("₹").trim()
        if (!s.matches(Regex("""(?:\d{1,10}|\d{1,3}(?:,\d{3})+|\d{1,2}(?:,\d{2})+,\d{3})(?:\.\d{1,2})?"""))) return null
        val n=s.replace(",","")
        if (n.substringBefore('.').length>10) return null
        return BigDecimal(n).movePointRight(2).longValueExact().takeIf { it>0 }
    }
    fun encode(b:Book):String {
        val clients=JSONArray()
        b.clients.forEach { clients.put(JSONArray(listOf(it.name,it.phone,it.email,it.notes,it.id,it.created.toString()))) }
        val sales=JSONArray()
        b.sales.forEach { s ->
            val entries=JSONArray()
            s.payments.forEach { entries.put(JSONArray(listOf(it.amount,it.ref,it.day.toString(),it.void))) }
            sales.put(JSONObject().put("customer",s.customer).put("title",s.title).put("details",s.details).put("id",s.id)
                .put("stage",s.stage.name).put("amount",s.amount).put("created",s.created.toString()).put("payments",entries)
                .put("follow",s.follow?.toString().orEmpty()).put("due",s.due?.toString().orEmpty())
                .put("followSent",s.followSent).put("dueSent",s.dueSent).put("history",JSONArray(s.history))
                .put("accepted",s.accepted?.toString().orEmpty()))
        }
        return JSONObject().put("clients",clients).put("sales",sales).toString()
    }
    fun decode(raw:String):Book {
        val data=JSONObject(raw)
        val clients=data.getJSONArray("clients")
        val sales=data.getJSONArray("sales")
        return Book(List(clients.length()) { i ->
            val c=clients.getJSONArray(i)
            Client(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),LocalDate.parse(c.getString(5)))
        },List(sales.length()) { i ->
            val s=sales.getJSONObject(i)
            val entries=s.getJSONArray("payments")
            val history=s.getJSONArray("history")
            fun date(key:String)=s.getString(key).takeIf { it.isNotBlank() }?.let(LocalDateTime::parse)
            Sale(s.getString("customer"),s.getString("title"),s.getString("details"),s.getString("id"),
                SalesStage.valueOf(s.getString("stage")),s.getLong("amount"),LocalDate.parse(s.getString("created")),
                List(entries.length()) { j -> entries.getJSONArray(j).let {
                    CollectionEntry(it.getLong(0),it.getString(1),LocalDate.parse(it.getString(2)),it.getBoolean(3))
                } },date("follow"),date("due"),s.getBoolean("followSent"),s.getBoolean("dueSent"),
                List(history.length()) { history.getString(it) },s.getString("accepted").takeIf { it.isNotBlank() }?.let(LocalDate::parse))
        })
    }
}
