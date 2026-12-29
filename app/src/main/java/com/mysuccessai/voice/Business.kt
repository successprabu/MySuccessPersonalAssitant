package com.mysuccessai.voice

import android.app.*
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.*
import android.widget.*
import java.time.*
import java.time.format.DateTimeFormatter

class Business(private val host:Activity,private val secretary:Secretary,private val personal:Personal,
               private val ai:OnPhone,private val speak:(String)->Unit) {
    private val store=MemoryStore(host)
    private val fmt=DateTimeFormatter.ofPattern("dd MMM yyyy · h:mm a")
    private fun ready()= !host.isFinishing && !host.isDestroyed && !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    private fun toast(s:String)=Toast.makeText(host,s,Toast.LENGTH_LONG).show()
    private fun load():Book? {
        if (!ready()) return null
        return runCatching { store.business() }.getOrElse { toast("Cannot unlock business records"); null }
    }
    private fun write(before:Book,next:Book):Boolean {
        if (!ready()) return false
        return runCatching {
            check(before==store.business())
            store.business(next)
            true
        }.getOrElse { toast("Reopen Business to check the latest records before retrying."); false }
    }
    private fun dialog(title:String)=AlertDialog.Builder(host).setTitle(title).setNegativeButton("Close",null)
    private fun show(builder:AlertDialog.Builder):AlertDialog {
        val d=builder.create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(ready()) d.show()
        return d
    }
    private fun menu(title:String,items:List<String>,pick:(Int)->Unit) {
        if(items.isEmpty()) return toast("No matching business records")
        show(dialog(title).setItems(items.toTypedArray()) { _,i -> if(ready()) pick(i) })
    }
    private fun field(label:String,value:String="",lines:Int=1)=EditText(host).apply {
        hint=label; isSingleLine=lines==1; minLines=lines; setText(value)
        isSaveEnabled=false; importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }
    private fun EditText.value()=text.toString().trim()
    private fun form(title:String,vararg fields:View,save:()->Boolean) {
        val box=LinearLayout(host).apply {
            orientation=LinearLayout.VERTICAL; setPadding(32,12,32,12)
            fields.forEach { addView(it) }
        }
        val d=show(dialog(title).setView(ScrollView(host).apply { addView(box) }).setPositiveButton("Save",null))
        d.getButton(-1)?.setOnClickListener { if(ready() && save()) d.dismiss() }
    }
    fun handle(raw:String):Boolean {
        val text=raw.trim().trimEnd('.','?','!')
        val lower=text.lowercase()
        BusinessRules.request(text)?.let { named(it); return true }
        val create=Regex("""(?i)^add customer (.+)$""").matchEntire(text)
        val search=Regex("""(?i)^find customer (.+)$""").matchEntire(text)
        when {
            lower in setOf("open business","business dashboard","business assistant","என் வணிகம்") -> dashboard()
            lower in setOf("daily business report","business report","sales report","வணிக அறிக்கை") -> report(true)
            lower in setOf("my customers","show customers","வாடிக்கையாளர்கள்") -> clients()
            lower in setOf("add customer","new customer") || create!=null -> editClient(seed=create?.groupValues?.get(1).orEmpty())
            search!=null -> clients(search.groupValues[1])
            lower in setOf("new enquiry","add enquiry","new inquiry","new quotation","create quotation") -> choose(lower.contains("quotation"))
            lower in setOf("sales enquiries","sales inquiries","show enquiries") -> list(0)
            lower in setOf("my quotations","open quotations","show quotations") -> list(1)
            lower in setOf("pending payments","outstanding payments","record payment","நிலுவை தொகை") -> list(2)
            lower in setOf("business follow ups","business follow-ups","payment reminders") -> reminders()
            else -> return false
        }
        return true
    }
    private fun named(request:ClientRequest) {
        val b=load() ?: return
        val matches=b.clients.filter { it.name.equals(request.name,true) }.ifEmpty {
            b.clients.filter { it.name.contains(request.name,true) }
        }
        if(matches.isEmpty()) { toast("No matching customer. Check the name or add a customer."); clients(request.name); return }
        menu("Confirm customer",matches.map { it.name+" · "+it.phone+" "+it.email }) { index ->
            val c=matches[index]
            if (request.type!="payment") editSale(c,quote=request.type=="quotation")
            else {
                val sales=b.sales.filter { it.customer==c.id && it.balance>0 }
                if (sales.isEmpty()) toast("No outstanding balance for this customer.")
                else menu("Choose sale · "+c.name,sales.map { it.number+" · "+it.title+" · "+BusinessRules.money(it.balance) }) {
                    receive(b,sales[it],request.amount)
                }
            }
        }
    }
    fun dashboard() {
        val b=load() ?: return
        val sales=b.sales
        val alert=if(store.enabled(82)) store.time(82).toString() else "off"
        menu("Business · "+BusinessRules.money(sales.sumOf { it.balance })+" outstanding",listOf(
            "Daily business report","Customers · "+b.clients.size,"Add customer","New enquiry","New quotation",
            "Enquiries · "+sales.count { it.stage==SalesStage.ENQUIRY },"Open quotations · "+sales.count { it.stage==SalesStage.QUOTED },
            "Record payment · "+sales.count { it.balance>0 }+" outstanding","Follow-ups & payment reminders","All sales · "+sales.size,
            "Daily report prompt · "+alert)) {
            when(it) {
                0 -> report(false)
                1 -> clients()
                2 -> editClient()
                3,4 -> choose(it==4)
                5,6,7 -> list(it-5)
                8 -> reminders()
                9 -> list(3)
                10 -> daily()
            }
        }
    }
    private fun clients(query:String="") {
        val b=load() ?: return
        val rows=b.clients.filter { it.name.contains(query,true) || it.phone.contains(query) || it.email.contains(query,true) }.sortedBy { it.name.lowercase() }
        menu("Customers",listOf("Search customers","Add customer")+rows.map { it.name+"\n"+it.phone+" "+it.email }) { i ->
            when(i) {
                0 -> {
                    val term=field("Name, phone or email",query)
                    show(dialog("Search").setView(term).setPositiveButton("Find") { _,_ -> clients(term.value()) })
                }
                1 -> editClient()
                else -> profile(rows[i-2])
            }
        }
    }
    private fun editClient(old:Client?=null,seed:String="") {
        val b=load() ?: return
        val name=field("Customer or company",old?.name ?: seed)
        val phone=field("Phone",old?.phone.orEmpty())
        val email=field("Email",old?.email.orEmpty())
        val notes=field("Notes · avoid secrets",old?.notes.orEmpty(),2)
        form("Customer",name,phone,email,notes) {
            val c=(old ?: Client("")).copy(name=name.value(),phone=phone.value(),email=email.value(),notes=notes.value())
            when {
                c.name.length !in 1..120 || c.notes.length>2000 -> { name.error="Use 1–120 characters and notes up to 2,000"; false }
                c.phone.isNotBlank() && !c.phone.matches(Regex("""\+?[\d ()-]{5,24}""")) -> { phone.error="Check phone number"; false }
                c.email.isNotBlank() && !android.util.Patterns.EMAIL_ADDRESS.matcher(c.email).matches() -> { email.error="Check email"; false }
                b.clients.any { it.id!=c.id && it.name.equals(c.name,true) && it.phone==c.phone && it.email.equals(c.email,true) } -> { name.error="Already saved"; false }
                write(b,b.copy(clients=listOf(c)+b.clients.filterNot { it.id==c.id })) -> { profile(c); true }
                else -> false
            }
        }
    }
    private fun profile(c:Client) {
        val b=load() ?: return
        val sales=b.sales.filter { it.customer==c.id }
        show(dialog(c.name).setMessage(listOf(c.phone,c.email,c.notes,"Sales · "+sales.size,
            "Outstanding · "+BusinessRules.money(sales.sumOf { it.balance })).filter { it.isNotBlank() }.joinToString("\n"))
            .setPositiveButton("Actions") { _,_ ->
                menu(c.name,listOf("New enquiry","New quotation","Sales history","Edit customer","Open dialer","Delete customer")) {
                    when(it) {
                        0,1 -> editSale(c,quote=it==1)
                        2 -> salesMenu(b,sales)
                        3 -> editClient(c)
                        4 -> if (c.phone.isBlank()) toast("Add a phone number first") else runCatching {
                            host.startActivity(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",c.phone,null)))
                        }.onFailure { toast("Dialer unavailable") }
                        5 -> if (sales.isNotEmpty()) toast("Remove linked sales first.") else
                            show(dialog("Delete this customer?").setPositiveButton("Delete") { _,_ ->
                                if(write(b,b.copy(clients=b.clients-c))) dashboard()
                            })
                    }
                }
            })
    }
    private fun choose(quote:Boolean) {
        val b=load() ?: return
        menu("Choose customer",listOf("Add a new customer")+b.clients.map { it.name+" · "+it.phone }) {
            if(it==0) editClient() else editSale(b.clients[it-1],quote=quote)
        }
    }
    private fun put(b:Book,s:Sale):Boolean {
        val next=b.copy(sales=listOf(s)+b.sales.filterNot { it.id==s.id })
        if (!write(b,next)) return false
        if(s.alarm!=null && !store.notificationsReady()) personal.permission() else detail(s)
        return true
    }
    private fun editSale(c:Client,old:Sale?=null,quote:Boolean=false) {
        val b=load() ?: return
        if (c !in b.clients || (old!=null && old !in b.sales)) return toast("Reopen the latest record")
        val title=field("Product or service",old?.title.orEmpty())
        val details=field("Customer-facing scope and terms",old?.details.orEmpty(),3)
        val amount=field("INR · total including any taxes",old?.amount?.takeIf { it>0 }?.let { BusinessRules.money(it).drop(1) }.orEmpty())
        amount.inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        amount.isEnabled=old?.paid==null || old.paid==0L
        val hint=TextView(host).apply { text="Scope and terms appear in quotation emails. Use activity notes for private details." }
        form((if(quote) "Quotation" else "Sales record")+" · "+c.name,title,hint,details,amount) {
            val value=BusinessRules.parse(amount.value())
            val stage=if(quote) SalesStage.QUOTED else old?.stage ?: SalesStage.ENQUIRY
            if (title.value().length !in 1..160 || details.value().length>2000) { title.error="Title required, up to 160 characters. Notes up to 2,000."; return@form false }
            if(value==null && (amount.value().isNotBlank() || stage in setOf(SalesStage.WON,SalesStage.QUOTED))) {
                amount.error="Enter a positive INR total with up to two decimal places"; return@form false
            }
            val sale=(old ?: Sale(c.id,"")).copy(title=title.value(),details=details.value(),amount=value ?: 0,stage=stage)
            put(b,sale.log(stage.label+" · "+BusinessRules.money(sale.amount)))
        }
    }
    private fun list(group:Int) {
        val b=load() ?: return
        salesMenu(b,b.sales.filter { when(group) {
            0 -> it.stage==SalesStage.ENQUIRY
            1 -> it.stage==SalesStage.QUOTED
            2 -> it.balance>0
            else -> true
        } })
    }
    private fun salesMenu(b:Book,sales:List<Sale>) {
        menu("Sales",sales.map { b.client(it).name+" · "+it.title+"\n"+it.status+" · "+BusinessRules.money(if(it.balance>0) it.balance else it.amount) }) { detail(sales[it]) }
    }
    fun reminders() {
        val b=load() ?: return
        val events=b.sales.flatMap { s ->
            listOfNotNull(s.follow?.let { Triple(it,"Follow up",s) },s.due?.takeIf { s.balance>0 }?.let { Triple(it,"Payment",s) })
        }.sortedBy { it.first }
        menu("Follow-ups & payments",events.map { (at,type,s) ->
            (if(at<=LocalDateTime.now()) "Due · " else "")+type+" · "+at.format(fmt)+"\n"+b.client(s).name+" · "+s.title
        }) { detail(events[it].third) }
    }
    private fun detail(s:Sale) {
        val b=load() ?: return
        if(s !in b.sales) return toast("Record changed. Reopen Business.")
        val c=b.client(s)
        val text=buildString {
            appendLine(s.number+" · "+s.status)
            appendLine(c.name+"\n"+s.details)
            appendLine("Total · "+BusinessRules.money(s.amount))
            if(s.stage==SalesStage.WON) {
                appendLine("Received · "+BusinessRules.money(s.paid))
                appendLine("Balance · "+BusinessRules.money(s.balance))
            }
            if(s.balance>0) appendLine("Payment due · "+(s.due?.format(fmt) ?: "Not scheduled"))
            s.follow?.let { appendLine("Follow up · "+it.format(fmt)) }
            appendLine("\nActivity")
            append(s.history.joinToString("\n"))
        }
        show(dialog(s.title).setMessage(text).setPositiveButton("Actions") { _,_ ->
            if(ready()) actions(b,c,s)
        })
    }
    private fun actions(b:Book,c:Client,s:Sale) {
        val options=linkedMapOf<String,()->Unit>()
        fun stage(target:SalesStage) {
            show(dialog("Mark as "+target.label+"?").setMessage("This updates your records only. Closing a lost sale cancels reminders.")
                .setPositiveButton("Confirm") { _,_ -> put(b,s.transition(target)) })
        }
        if(s.stage==SalesStage.ENQUIRY) options["Create quotation"]={ editSale(c,s,true) }
        if(s.stage==SalesStage.QUOTED) {
            options["Mark accepted"]={ stage(SalesStage.WON) }
            options["Draft quotation email"]={ draft(c,s,0) }
        }
        if(s.balance>0) {
            options["Record payment"]={ receive(b,s) }
            options["Schedule payment reminder"]={ schedule(b,s,true) }
            options["Draft payment reminder"]={ draft(c,s,1) }
            if(s.due!=null) options["Remove payment date"]={ put(b,s.copy(due=null,dueSent=false).log("Payment date removed")) }
        }
        if(s.payments.isNotEmpty()) options["Payment history & corrections"]={ payments(b,s) }
        if(s.stage!=SalesStage.LOST) {
            options["Schedule follow-up"]={ schedule(b,s,false) }
            if(s.follow!=null) options["Complete follow-up"]={ put(b,s.copy(follow=null,followSent=false).log("Follow-up completed")) }
            options["Draft customer follow-up"]={ draft(c,s,2) }
        }
        options["Edit record"]={ editSale(c,s) }
        options["Add activity note"]={
            val note=field("Call notes or next step",lines=3)
            form("Activity",note) { note.value().isNotEmpty() && put(b,s.log(note.value().take(500))) }
        }
        if(s.stage==SalesStage.LOST) options["Reopen enquiry"]={ stage(SalesStage.ENQUIRY) }
        else if(s.paid==0L) options["Mark lost"]={ stage(SalesStage.LOST) }
        if(s.paid==0L) options["Delete record"]={
            show(dialog("Delete "+s.number+"?").setMessage("Permanently remove this record, its alerts and any voided payment history.")
                .setPositiveButton("Delete") { _,_ -> if(write(b,b.copy(sales=b.sales-s))) dashboard() })
        }
        menu(s.title,options.keys.toList()) { options.values.elementAt(it)() }
    }
    private fun draft(c:Client,s:Sale,kind:Int) {
        val ref=s.number+" · "+s.title
        val text=when(kind) {
            0 -> "Please review our quotation for "+s.title+".\n\n"+s.details+"\n\nTotal: "+BusinessRules.money(s.amount)+". Please confirm if you would like to proceed."
            1 -> "Our records show an outstanding balance of "+BusinessRules.money(s.balance)+" for "+ref+
                (s.due?.let { ", due "+it.format(fmt) } ?: "")+". If you have already paid, please share the payment reference so we can update our records."
            else -> "I’m following up on "+s.title+". Could you please share your feedback and let me know what you would like to do next?"
        }
        secretary.businessDraft(listOf("Quotation","Payment reminder","Follow-up")[kind]+" · "+ref,c.email,"Hello "+c.name+",\n\n"+text+"\n\nThank you.")
    }
    private fun receive(b:Book,s:Sale,proposed:Long?=null) {
        val amount=field("Amount received in INR",proposed?.let { BusinessRules.money(it).drop(1) }.orEmpty())
        amount.inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val ref=field("Optional receipt reference")
        form("Balance · "+BusinessRules.money(s.balance),amount,ref) {
            val value=BusinessRules.parse(amount.value())
            if(value==null || value>s.balance) { amount.error="Enter a positive amount up to the balance"; return@form false }
            if(ref.value().length>100) { ref.error="Use up to 100 characters"; return@form false }
            val entry=CollectionEntry(value,ref.value())
            val next=runCatching { s.receive(entry) }.getOrElse { ref.error="This reference is already recorded"; return@form false }
            val warning=if(entry.ref.isBlank() && s.payments.any { !it.void && it.day==entry.day && it.amount==value })
                "Same amount already recorded today. Check for a duplicate.\n\n" else ""
            show(dialog("Confirm payment entry").setMessage(warning+b.client(s).name+" · "+s.title+"\nReceived "+BusinessRules.money(value)+
                "\nRemaining "+BusinessRules.money(next.balance)+"\n\nThis records a payment only. No funds move.")
                .setPositiveButton("Record") { _,_ -> put(b,next) })
            true
        }
    }
    private fun payments(b:Book,s:Sale) {
        menu("Select to correct",s.payments.map { (if(it.void) "Voided · " else "")+it.day+" · "+BusinessRules.money(it.amount)+"\n"+it.ref }) { i ->
            if(!s.payments[i].void) show(dialog("Void this entry?").setMessage("Restores the balance and any payment reminder. No refund is issued.")
                .setPositiveButton("Void entry") { _,_ -> put(b,s.reverse(i)) })
        }
    }
    private fun schedule(b:Book,s:Sale,payment:Boolean) {
        val start=(if(payment) s.due else s.follow) ?: LocalDateTime.now().plusDays(1)
        DatePickerDialog(host,{ _,y,m,d ->
            TimePickerDialog(host,{ _,h,min ->
                val at=LocalDateTime.of(y,m+1,d,h,min)
                if(at<=LocalDateTime.now()) toast("Choose a future date and time")
                else put(b,if(payment) s.copy(due=at,dueSent=false).log("Payment due "+at.format(fmt))
                    else s.copy(follow=at,followSent=false).log("Follow up "+at.format(fmt)))
            },start.hour,start.minute,false).show()
        },start.year,start.monthValue-1,start.dayOfMonth).show()
    }
    private fun daily() {
        val time=store.time(82)
        val b=dialog("Private daily report prompt").setMessage("Android may delay the alert. Open the notification to see the report. No automatic speech.")
            .setPositiveButton("Set time") { _,_ ->
                TimePickerDialog(host,{ _,h,m ->
                    if(ready()) { store.businessReport(true,LocalTime.of(h,m)); personal.permission(); toast("Daily prompt scheduled") }
                },time.hour,time.minute,false).show()
            }
        if(store.enabled(82)) b.setNeutralButton("Disable") { _,_ -> store.businessReport(false); toast("Daily prompt off") }
        show(b)
    }
    fun report(read:Boolean) {
        val book=load() ?: return
        val body=book.report(LocalDateTime.now())
        val b=dialog("Business report").setMessage(body).setPositiveButton("Review reminders") { _,_ -> reminders() }
        if(ai.available) b.setNeutralButton("AI priorities") { _,_ ->
            if(ready()) ai.assist("Suggest three follow-up priorities from this INR report. Do not invent figures or take actions.",body) {
                show(dialog("Suggested priorities · verify figures").setMessage(it))
            }
        }
        show(b)
        if(read) speak(body.take(3000))
    }
}
