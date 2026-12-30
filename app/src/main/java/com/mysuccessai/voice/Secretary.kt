package com.mysuccessai.voice

import android.app.*
import android.content.Intent
import android.net.Uri
import android.view.*
import android.widget.*
import java.time.*
import java.time.format.DateTimeFormatter

class Secretary(private val host:Activity,private val agenda:Agenda,private val personal:Personal,
                private val mail:Mail,private val ai:OnPhone,private val speak:(String)->Unit) {
    private val store=MemoryStore(host)
    private val fmt=DateTimeFormatter.ofPattern("EEE d MMM · h:mm a")
    private fun local(time:Long)=LocalDateTime.ofInstant(Instant.ofEpochMilli(time),ZoneId.systemDefault())
    private fun ready()= !host.isFinishing && !host.isDestroyed && !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    private fun toast(s:String)=Toast.makeText(host,s,Toast.LENGTH_LONG).show()
    private fun dialog(title:String)=AlertDialog.Builder(host).setTitle(title).setNegativeButton("Close",null)
    private fun show(b:AlertDialog.Builder) {
        if (!ready()) return
        val d=b.create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.show()
    }
    private fun menu(title:String,labels:List<String>,choose:(Int)->Unit) {
        show(dialog(title).setItems(labels.toTypedArray()) { _,i -> if(ready()) choose(i) })
    }
    private fun tasks()=runCatching { store.read().filter { it.kind==Kind.TASK && !it.done }.sortedBy { it.due ?: LocalDateTime.MAX } }
        .getOrElse { toast("Personal tasks unavailable"); emptyList() }
    private fun documents()=runCatching { store.documents() }.getOrElse { toast("Documents unavailable"); emptyList() }
    private fun Preview.topic()=SecretaryRules.topic(subject.ifBlank { title })
    private fun Preview.content()=subject+" "+body
    private fun current(item:Preview):Boolean {
        if (!ready()) return false
        if (MailStore.current(item)) return true
        toast("Preview expired. Refresh your mail.")
        return false
    }
    private fun ranked():List<Pair<Preview,MailPriority>> {
        val now=LocalDateTime.now()
        return MailStore.rows().map { it to SecretaryRules.priority(it.title+" "+it.content(),local(it.time),now) }
            .sortedWith(compareBy<Pair<Preview,MailPriority>> { it.second.order }
                .thenBy { it.second.due ?: LocalDateTime.MAX }.thenBy { it.first.reviewed }.thenByDescending { it.first.time })
    }
    fun handle(raw:String):Boolean {
        val section=SecretaryRules.route(raw)
        if (section!=null) { open(section); return true }
        val topic=SecretaryRules.followRequest.matchEntire(raw.trim())?.groupValues?.get(1) ?: return false
        if (ready()) {
            val time=SecretaryRules.followTime(topic,LocalDateTime.now())
            show(dialog("Review follow-up").setMessage(topic+"\n\n"+(time?.format(fmt) ?: "Choose a future time in the editor.")+
                "\nThis creates a personal reminder only. Check for replies manually before drafting.")
                .setPositiveButton("Edit reminder") { _,_ -> if (ready()) schedule(topic,time,false) })
        }
        return true
    }
    fun open(section:Desk) {
        if (!ready()) return
        if (ai.busy) return toast("Wait for local processing.")
        when(section) {
            Desk.HOME -> menu("Executive secretary",listOf("Work briefing",menuCount("Prioritize email",MailStore.rows().size," previews"),
                "Prepare next meeting","Today's meetings","Tomorrow's meetings","Summarize a document",
                "Review follow-ups","Draft a professional email","Mail & calendar setup")) {
                if (it==8) mail.dashboard() else open(listOf(Desk.BRIEF,Desk.EMAIL,Desk.NEXT,Desk.MEETINGS,Desk.TOMORROW,Desk.DOCUMENTS,Desk.FOLLOW,Desk.WRITE)[it])
            }
            Desk.BRIEF -> briefing()
            Desk.EMAIL -> inbox()
            Desk.MEETINGS,Desk.NEXT,Desk.TOMORROW -> meetings(section)
            Desk.DOCUMENTS -> files()
            Desk.FOLLOW -> followups()
            Desk.WRITE -> compose("","",3)
        }
    }
    private fun briefing() {
        val items=ranked()
        val today=LocalDate.now()
        val due=tasks().filter { it.due?.toLocalDate()?.let { day -> day<=today }==true }
        val top=items.filter { it.second.order<=3 }
        val text=buildString {
            appendLine(summaryCounts("Mail previews" to items.size, "Flagged" to top.size))
            top.take(3).forEach { appendLine(it.second.label+" · "+it.first.topic()) }
            if (due.isNotEmpty()) appendLine("\nDue or overdue · "+due.size)
            due.take(4).forEach { appendLine(it.due?.format(fmt)+" · "+it.text.take(130)) }
            val tracked=MailStore.tracked(host).size
            if (tracked>0) appendLine("\nTracked mail · $tracked")
        }
        agenda.summary(today) { summary ->
            if (!ready()) return@summary
            if (items.any { !MailStore.current(it.first) }) return@summary toast("Mail changed. Refresh briefing.")
            val body=listOf(text.trim(),summary).filter { it.isNotBlank() }
                .joinToString("\n\n").ifEmpty { "Nothing to report." }
            show(dialog("Work briefing").setMessage(body).setPositiveButton("Email") { _,_ -> open(Desk.EMAIL) }
                .setNeutralButton("Meetings") { _,_ -> open(Desk.MEETINGS) })
            speak(body.take(3000))
        }
    }
    private fun inbox() {
        val list=ranked()
        if (list.isEmpty()) {
            show(dialog("No mail previews").setMessage("Enable Gmail previews or use the read-only USB import. Only available items are ranked.")
                .setPositiveButton("Mail setup") { _,_ -> mail.dashboard() })
            return
        }
        menu("Email · previews only",list.map { (p,r) ->
            (if (p.reviewed) "✓ " else "")+r.label+" · "+p.title.take(65)+"\n"+p.content().trim().take(110)
        }) { i ->
            val (p,r)=list[i]
            if (!current(p)) return@menu
            p.reviewed=true
            val text=r.label+" · "+local(p.time).format(fmt)+"\n"+p.content().trim()
            show(dialog(p.title).setMessage(text).setPositiveButton("Draft reply") { _,_ ->
                if (current(p)) compose(p.topic(),p.address,0,source=p.content())
            }.setNeutralButton("More") { _,_ ->
                if (current(p)) menu("Mail actions",listOf("Create follow-up reminder","Draft professional follow-up","Review summary & tasks","Open original in Gmail")) {
                    if (current(p)) when(it) {
                        0 -> schedule(p.topic(),r.due)
                        1 -> compose(p.topic(),p.address,1,source=p.content())
                        2 -> document(p.topic(),p.content())
                        3 -> runCatching { p.open?.send() ?: mail.handle(OfficeTask.GMAIL) }.onFailure { toast("Open Gmail manually.") }
                    }
                }
            })
        }
    }
    private fun schedule(topic:String,date:LocalDateTime?=null,suggestTomorrow:Boolean=true) {
        val label="Follow up · "+topic.take(200)
        val old=tasks().firstOrNull { it.text.equals(label,true) }
        val at=date?.takeIf { it>LocalDateTime.now() } ?: if(suggestTomorrow) LocalDate.now().plusDays(1).atTime(9,0) else null
        personal.edit(old ?: Memory(label,Kind.TASK,at,followUp=true))
    }
    private fun followups() {
        val saved=tasks().filter { it.followUp || it.text.startsWith("Follow up · ") || it.text.startsWith("Mail · ") }
        val tracked=MailStore.tracked(host)
        val entries=saved.map { it.text.removePrefix("Follow up · ").removePrefix("Mail · ") }+tracked.map { it.second }
        val labels=saved.map { (it.due?.format(fmt) ?: "Unscheduled")+"\n"+it.text }+tracked.map { "Tracked mail · "+it.second }
        menu("Follow-ups",labels+listOf("Add follow-up","Manage tracked mail")) { index ->
            if (index==entries.size) { schedule(""); return@menu }
            if (index>entries.size) { mail.handle(OfficeTask.FOLLOWUPS); return@menu }
            val topic=entries[index]
            val record=saved.getOrNull(index)
            val related=MailStore.rows().filter { SecretaryRules.related(topic,it.title+" "+it.content()) }.take(3)
            val evidence=related.joinToString("\n\n") { local(it.time).format(fmt)+" · "+it.title+"\n"+it.body.take(160) }
            show(dialog(topic).setMessage("Check Gmail for replies first. Keyword matches cannot establish thread or reply status.\n\n"+
                evidence.ifBlank { "No matching live previews." })
                .setPositiveButton("Review draft") { _,_ -> compose(topic,"",1) }
                .setNeutralButton("Manage") { _,_ ->
                    if (ready()) menu("Review follow-up",listOf("Open Gmail","Edit or schedule reminder","Mark complete")) {
                        when(it) {
                            0 -> mail.handle(OfficeTask.GMAIL)
                            1 -> if (record!=null) personal.edit(record) else schedule(topic)
                            2 -> if (record!=null) personal.reviewTask(record) else {
                                val key=tracked[index-saved.size].first
                                MailStore.save(host,MailStore.tracked(host).filterNot { row -> row.first==key })
                                toast("Mail tracking completed")
                            }
                        }
                    }
                })
        }
    }
    private fun meetings(mode:Desk) {
        val date=LocalDate.now().plusDays(if(mode==Desk.TOMORROW) 1 else 0)
        agenda.meetings(date,if(mode==Desk.NEXT) 7 else 1) { rows ->
            val list=if(mode==Desk.NEXT) SecretaryRules.upcoming(rows,System.currentTimeMillis()) else rows
            if (list.isEmpty()) {
                toast(if (mode==Desk.NEXT) "No current or upcoming timed meetings in seven days." else "No visible meetings for $date")
                return@meetings
            }
            fun label(m:Meeting)=if (m.allDay) "All day · "+m.title else local(m.start).format(fmt)+" · "+m.title
            fun prepare(m:Meeting) {
                val conflict=SecretaryRules.conflicts(m,rows)
                val work=tasks().filter { SecretaryRules.related(m.title,it.text) }.take(4)
                val previews=MailStore.rows().filter { SecretaryRules.related(m.title,it.content()+" "+it.title) }.take(3)
                val passages=documents().flatMap { PrivateRules.passages(it.text.substringBefore('\n'),it.text.substringAfter('\n')) }
                val hits=PrivateRules.rank(m.title,passages).filter { SecretaryRules.related(m.title,it.text+" "+it.source) }
                val brief=buildString {
                    appendLine(label(m))
                    if (!m.allDay) appendLine("Ends "+local(m.end).format(fmt))
                    if (conflict.isNotEmpty()) appendLine("\nOverlaps\n"+conflict.joinToString("\n") { label(it) })
                    appendLine("\nSuggested agenda\n1. Confirm the desired outcome.\n2. Review progress and blockers.\n3. Agree on owners and due dates.")
                    if (work.isNotEmpty()) appendLine("\nRelated tasks\n"+work.joinToString("\n") { it.text.take(160) })
                    if (previews.isNotEmpty()) appendLine("\nPossible mail matches\n"+previews.joinToString("\n") { it.title+" · "+it.content().take(140) })
                    if (hits.isNotEmpty()) appendLine("\nPossible document matches\n"+hits.joinToString("\n") { it.source+" · "+it.text.take(170) })
                }
                show(dialog("Meeting preparation").setMessage(brief)
                    .setPositiveButton("Actions") { _,_ ->
                        if (ready()) menu("Meeting actions",listOf("Draft agenda email","Capture meeting notes","Schedule follow-up","Suggest questions with local AI")) {
                            when(it) {
                                0 -> compose(m.title,"",2)
                                1 -> personal.edit(Memory("Meeting · "+m.title+"\nDecisions\n\nOwners and deadlines\n"))
                                2 -> schedule(m.title,local(m.end).plusMinutes(30))
                                3 -> ai.assist("Suggest three concise preparation questions based on these meeting details.",brief) { result ->
                                    show(dialog("Suggested questions").setMessage(result))
                                }
                            }
                        }
                    }.setNeutralButton("Read aloud") { _,_ -> if (ready()) speak(brief.take(3000)) })
            }
            if (mode==Desk.NEXT) prepare(list.first())
            else menu("Calendar · $date",list.map { label(it) }) { prepare(list[it]) }
        }
    }
    private fun files() {
        val docs=documents()
        menu("Document briefing",docs.map { it.text.substringBefore('\n') }+"Import or manage files") { i ->
            if (i==docs.size) ai.menu()
            else document(docs[i].text.substringBefore('\n'),docs[i].text.substringAfter('\n'))
        }
    }
    private fun document(name:String,text:String) {
        val digest=SecretaryRules.digest(text)
        val summary=digest.render()
        show(dialog(name).setMessage("Selected excerpts\n\n"+summary)
            .setPositiveButton("Actions") { _,_ ->
                if (ready()) menu("Use this summary",listOf("Review action items","Save as editable note","Draft email summary","Generate local AI summary","Read selected excerpts")) {
                    when(it) {
                        0 -> if (digest.actions.isEmpty()) toast("No clear action items.") else
                            menu("Choose a task to review",digest.actions) { i -> personal.edit(Memory(name+" · "+digest.actions[i],Kind.TASK)) }
                        1 -> personal.edit(Memory((name+"\n"+summary).take(1200)))
                        2 -> compose(name,"",3,"Hello,\n\nHere are the selected points from "+name+".\n\n"+summary+"\n\nThank you.")
                        3 -> ai.assist("Summarize the excerpts in three bullets. Flag decisions and deadlines.",summary) { result ->
                            show(dialog("AI summary · verify against source").setMessage(result)
                                .setPositiveButton("Edit note") { _,_ -> if (ready()) personal.edit(Memory((name+"\n"+result).take(1200))) })
                        }
                        4 -> speak(summary.take(3000))
                    }
                }
            }.setNeutralButton("Source") { _,_ -> if (ready()) show(dialog(name).setMessage(text.take(12000))) })
    }
    fun businessDraft(subject:String,to:String,body:String) = compose(subject,to,3,body)
    private fun compose(topic:String,address:String,style:Int,initial:String?=null,source:String="") {
        if (!ready()) return
        val box=LinearLayout(host).apply { orientation=LinearLayout.VERTICAL; setPadding(32,12,32,12) }
        fun field(label:String,value:String,single:Boolean=true)=EditText(host).apply {
            hint=label
            isSingleLine=single
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setText(value)
            box.addView(this)
        }
        val recipient=field("One recipient · required",address)
        val subject=field("Subject",when(style) {
            0 -> "Re: "+topic
            1 -> "Follow-up on "+topic
            2 -> "Agenda for "+topic
            else -> topic
        })
        val body=field("Message",initial ?: SecretaryRules.draft(topic,style),false)
        val builder=dialog("New email · review before Gmail").setView(ScrollView(host).apply { addView(box) })
            .setPositiveButton("Review",null)
        if (ai.available) builder.setNeutralButton("AI rewrite",null)
        val d=builder.create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.show()
        if (ai.available) d.getButton(-3).setOnClickListener {
            if (ready()) {
                val title=subject.text.toString()
                val draft=body.text.toString()
                ai.assist("Rewrite the draft professionally using the context. Return only the email body.",
                    "Subject: "+title.take(140)+"\nDraft: "+draft.take(850)+"\nContext: "+source.take(500)) {
                    if (d.isShowing && ready()) {
                        val rewrite=it
                        show(dialog("Review AI rewrite").setMessage(rewrite).setPositiveButton("Use text") { _,_ ->
                            if (ready() && body.text.toString()==draft) body.setText(rewrite)
                            else toast("Draft changed. Try again.")
                        })
                    }
                }
            }
        }
        d.getButton(-1).setOnClickListener {
            if (!ready()) return@setOnClickListener
            val to=recipient.text.toString().trim()
            val title=subject.text.toString().trim()
            val message=body.text.toString().trim()
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(to).matches() || to.length>254) {
                recipient.error="Enter one valid email address"; return@setOnClickListener
            }
            if (title.isBlank() || title.length>200 || title.any { it.isISOControl() }) {
                subject.error="Use a single line up to 200 characters"; return@setOnClickListener
            }
            if (message.isBlank() || message.length>10000) { body.error="Enter up to 10,000 characters"; return@setOnClickListener }
            d.dismiss()
            show(dialog("Check recipient and content").setMessage("To · $to\n$title\n\n$message\n\nOpens a new Gmail draft. Send manually in Gmail.")
                .setNegativeButton("Edit") { _,_ -> compose(title,to,3,message,source) }
                .setPositiveButton("Open Gmail") { _,_ ->
                    if (ready()) agenda.launch(Intent(Intent.ACTION_SENDTO,Uri.parse("mailto:"+Uri.encode(to,"@")+
                        "?subject="+Uri.encode(title)+"&body="+Uri.encode(message))).setPackage(OfficeRules.GMAIL)
                        .putExtra(Intent.EXTRA_EMAIL,arrayOf(to)).putExtra(Intent.EXTRA_SUBJECT,title).putExtra(Intent.EXTRA_TEXT,message))
                })
        }
    }
}
