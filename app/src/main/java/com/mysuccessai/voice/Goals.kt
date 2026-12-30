package com.mysuccessai.voice

import android.app.*
import android.content.*
import android.net.Uri
import android.os.SystemClock
import android.text.InputType
import android.view.*
import android.widget.*
import java.time.*
import java.time.format.DateTimeFormatter

class Goals(private val host:Activity,private val mail:Mail,private val personal:Personal,
            private val secretary:Secretary,private val ai:OnPhone,private val speak:(String)->Unit) {
    private val store=MemoryStore(host)
    private val fmt=DateTimeFormatter.ofPattern("EEE d MMM yyyy · h:mm a")
    private var ticket=0
    private var verified:Goal?=null
    private var until=0L
    fun stop() { ticket++; verified=null }
    private fun ready()= !host.isFinishing && !host.isDestroyed && !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    private fun toast(text:String)=Toast.makeText(host,text,Toast.LENGTH_LONG).show()
    private fun rows()=runCatching { store.goals() }.getOrElse { toast("Cannot unlock goals"); emptyList() }
    private fun save(old:Goal?,next:Goal?):Boolean {
        if (!ready()) return false
        return runCatching {
            val list=store.goals()
            if (old!=null) check(old in list)
            val other=list.filterNot { it.id==old?.id }
            if (next!=null && !next.closed && other.any { !it.closed &&
                (it.title.equals(next.title,true) || (next.link!=null && it.link?.thread==next.link.thread)) }) {
                toast("Already tracking this goal or thread."); return false
            }
            store.goals(listOfNotNull(next)+other)
            true
        }.getOrElse { toast("Check Goals before retrying. The record changed or could not be saved."); false }
    }
    private fun change(g:Goal,n:Goal) { if(save(g,n)) detail(n) }
    private fun dialog(title:String)=AlertDialog.Builder(host).setTitle(title).setNegativeButton("Close",null)
    private fun show(b:AlertDialog.Builder):AlertDialog {
        val d=b.create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (ready()) d.show()
        return d
    }
    private fun menu(title:String,labels:List<String>,action:(Int)->Unit) {
        show(dialog(title).setItems(labels.toTypedArray()) { _,i -> if(ready()) action(i) })
    }
    private fun input(label:String,value:String="")=EditText(host).apply {
        hint=label; setText(value); isSaveEnabled=false
        importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }
    private fun form(vararg fields:View)=ScrollView(host).apply {
        addView(LinearLayout(host).apply {
            orientation=LinearLayout.VERTICAL; setPadding(32,10,32,16)
            fields.forEach { addView(it) }
        })
    }
    fun handle(raw:String):Boolean {
        when(raw.trim().trimEnd('.','?','!').lowercase()) {
            "goals","my goals","open goals","delegated tasks","என் இலக்குகள்" -> dashboard()
            "new goal","create goal","delegate a task" -> edit(null)
            "goal progress","goal status","progress report","இலக்கு நிலை" -> report()
            "track email replies","watch a thread" -> link(null)
            else -> {
                val draft=GoalRules.parse(raw,LocalDateTime.now()) ?: return false
                edit(null,draft)
            }
        }
        return true
    }
    fun dashboard() {
        if (!ready()) return
        val all=rows().sortedBy { it.due }
        val active=all.filterNot { it.closed }
        val history=all.filter { it.closed }
        menu(menuCount("Goals",active.size," active"),listOf("Create a goal","Track a Gmail thread","Progress report",menuCount("Completed & cancelled",history.size))+
            active.map { it.stage.label+" · "+it.progress+"% · "+it.title+"\n"+it.due.format(fmt) }) { i ->
            when(i) {
                0 -> edit(null)
                1 -> link(null)
                2 -> report()
                3 -> if (history.isEmpty()) toast("No closed goals") else menu("History",history.map { it.stage.label+" · "+it.title }) { detail(history[it]) }
                else -> detail(active[i-4])
            }
        }
    }
    private fun report() {
        if (!ready()) return
        val all=rows()
        val open=all.filterNot { it.closed }.sortedBy { it.due }
        val body=buildString {
            appendLine(summaryCounts("Active" to open.size,
                "Overdue" to open.count { it.due<=LocalDateTime.now() },
                "Completed" to all.count { it.stage==Stage.DONE },
                "Blocked" to open.count { it.stage==Stage.BLOCKED },
                "Awaiting approval" to open.count { it.stage==Stage.APPROVE })
                .ifEmpty { "No active or completed goals." })
            open.forEach { appendLine("\n"+it.title+" · "+it.progress+"% · "+it.stage.label+"\n"+it.steps.getOrNull(it.index).orEmpty()+" · "+it.due.format(fmt)) }
        }
        show(dialog("Progress report").setMessage(body).setPositiveButton("Goals") { _,_ -> dashboard() })
        speak(body.take(3000))
    }
    private fun edit(old:Goal?,seed:Goal?=old) {
        if (!ready()) return
        val title=input("Goal or outcome",seed?.title.orEmpty())
        val steps=input("One step per line · leave blank to suggest",seed?.steps?.joinToString("\n").orEmpty())
        val conditional=seed?.conditional==true
        steps.isEnabled=!conditional && (old==null || old.index==0)
        var due=seed?.due ?: LocalDateTime.now().plusDays(1).withSecond(0).withNano(0)
        val date=Button(host).apply {
            text=due.format(fmt)
            setOnClickListener {
                DatePickerDialog(host,{ _,y,m,d ->
                    TimePickerDialog(host,{ _,hour,minute ->
                        due=LocalDateTime.of(y,m+1,d,hour,minute)
                        text=due.format(fmt)
                    },due.hour,due.minute,false).show()
                },due.year,due.monthValue-1,due.dayOfMonth).show()
            }
        }
        val info=TextView(host).apply {
            text=if (conditional) "Deadline prompts a review. Link an imported email and check via USB before drafting. No automatic sends."
            else "Review the suggested plan. A private alert reminds you at the selected time. Start a step from Goals."
        }
        val b=dialog("Review goal").setView(form(info,title,steps,date)).setPositiveButton("Save",null)
        if (steps.isEnabled && ai.available) b.setNeutralButton("AI plan",null)
        val d=show(b)
        if (steps.isEnabled && ai.available) d.getButton(-3).setOnClickListener {
            val q=title.text.toString().trim()
            if (q.isEmpty()) title.error="Enter a goal" else ai.assist("Suggest 3 to 6 short steps, one per line. No introduction.",q) { plan ->
                if(d.isShowing) steps.setText(plan.lines().filter { it.isNotBlank() }.take(12).joinToString("\n") { it.take(200) })
            }
        }
        d.getButton(-1).setOnClickListener {
            val name=title.text.toString().trim()
            if(name.length !in 2..180 || name.any { it.isISOControl() }) { title.error="Enter a single line, 2–180 characters"; return@setOnClickListener }
            if(due<=LocalDateTime.now()) { toast("Choose a future time"); return@setOnClickListener }
            val list=steps.text.toString().lines().map { it.trim() }.filter { it.isNotBlank() }
            if(list.isEmpty()) { steps.setText(GoalRules.plan(name).joinToString("\n")); toast("Review the steps and save again."); return@setOnClickListener }
            if(list.size>12 || list.any { it.length>200 }) { steps.error="Up to 12 steps, 200 characters each"; return@setOnClickListener }
            val n=(seed ?: Goal(name,list,due)).copy(title=name,steps=list,due=due,notified=false)
                .log(if(old==null) "Plan accepted" else "Plan updated")
            if(save(old,n)) {
                d.dismiss()
                if (!store.notificationsReady()) personal.permission() else detail(n)
            }
        }
    }
    private fun detail(g:Goal) {
        if (!ready()) return
        val text=buildString {
            appendLine(g.stage.label+" · "+g.progress+"%")
            appendLine("Due "+g.due.format(fmt))
            if (g.conditional) appendLine(if(g.link==null) "Link a USB email to enable checks." else "Linked · "+g.to)
            g.steps.forEachIndexed { i,s -> appendLine((if(i<g.index || g.stage==Stage.DONE) "✓ " else if(i==g.index) "→ " else "○ ")+s) }
            appendLine("\nActivity")
            append(g.history.joinToString("\n"))
        }
        val b=dialog(g.title).setMessage(text)
        if (g.closed) b.setPositiveButton("Delete") { _,_ ->
            show(dialog("Permanently delete this goal?").setPositiveButton("Delete") { _,_ -> if(save(g,null)) dashboard() })
        } else b.setPositiveButton("Actions") { _,_ -> actions(g) }
        show(b)
    }
    private fun actions(g:Goal) {
        val items=linkedMapOf<String,()->Unit>()
        if (g.conditional && g.stage!=Stage.HANDOFF) {
            if (g.link==null) items["Link Gmail thread"]={ link(g) }
            else items["Check thread via USB"]={ checkThread(g) }
            if (g.stage==Stage.APPROVE) items["Review draft"]={ review(g) }
            items["Inspect Gmail"]={ mail.handle(OfficeTask.GMAIL) }
        }
        if (!g.conditional) {
            if(g.stage==Stage.ACTIVE) items["Complete current step"]={ change(g,g.advance()) }
            else items["Resume"]={ change(g,g.copy(stage=Stage.ACTIVE).log("Resumed")) }
            items["Work on step"]={ work(g) }
            items["Waiting for someone"]={ note(g,Stage.WAIT) }
        }
        if(g.stage!=Stage.HANDOFF) {
            items["Record blocker"]={ note(g,Stage.BLOCKED) }
            items["Edit or reschedule"]={ edit(g) }
        }
        items["Add progress note"]={ note(g,g.stage) }
        items["Record final outcome"]={ note(g,Stage.DONE) }
        items["Cancel goal"]={
            show(dialog("Cancel this goal and its alert?").setPositiveButton("Cancel goal") { _,_ ->
                change(g,g.copy(stage=Stage.CANCEL,draft="").log("Cancelled"))
            })
        }
        menu(g.title,items.keys.toList()) { items.values.elementAt(it)() }
    }
    private fun note(g:Goal,stage:Stage) {
        val field=input("Record what happened")
        show(dialog(stage.label).setView(field).setPositiveButton("Save") { _,_ ->
            val text=field.text.toString().trim().take(500)
            if (text.isBlank()) toast("No changes made") else change(g,g.copy(stage=stage,
                draft=if(stage==Stage.DONE) "" else g.draft).log(stage.label+" · "+text))
        })
    }
    private fun work(g:Goal) {
        val options=listOf(Desk.WRITE,Desk.NEXT,Desk.DOCUMENTS,Desk.EMAIL)
        menu(g.steps[g.index],listOf("Draft email","Prepare meeting","Review document","Prioritize email","Suggest next action locally")) {
            if(it<4) secretary.open(options[it]) else ai.assist("Suggest one practical next action. Do not claim completion.",g.title+"\n"+g.steps[g.index]) { text ->
                show(dialog("Suggestion").setMessage(text))
            }
        }
    }
    private fun link(g:Goal?) {
        val messages=MailStore.rows().filter { it.key.startsWith("usb:") && it.thread.isNotEmpty() && it.address.isNotBlank() }
        menu("Choose the message to monitor",listOf("Choose sent email via USB","Import unread via USB")+
            messages.map { it.address+"\n"+it.subject }) { i ->
            if(i==0) { sent(g); return@menu }
            if(i==1) { mail.fetch(); return@menu }
            val p=messages[i-2]
            if(!MailStore.current(p)) return@menu toast("Preview expired")
            confirmLink(g,p.thread,p.key.removePrefix("usb:"),p.address,p.subject.ifBlank { p.title })
        }
    }
    private fun sent(g:Goal?) {
        val pin=input("10-digit pairing code").apply { inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        show(dialog("Choose sent email").setMessage("Run python tools/gmail_usb.py --sent on your trusted laptop. Reads recipients and subjects for up to 20 recent sent messages. Only single-recipient messages can be linked.")
            .setView(pin).setPositiveButton("Fetch") { _,_ ->
                val code=pin.text.toString().trim()
                if (!ready() || !code.matches(Regex("[0-9]{10}"))) return@setPositiveButton toast("Enter the 10-digit code")
                val stamp=++ticket
                Thread {
                    val result=runCatching { MailImport.sent(code).filter { it.thread.isNotEmpty() && it.address.isNotBlank() } }
                    host.runOnUiThread {
                        if (stamp!=ticket || !ready()) return@runOnUiThread
                        val list=result.getOrNull() ?: return@runOnUiThread toast("Check USB, pairing code and --sent mode.")
                        if (list.isEmpty()) return@runOnUiThread toast("No eligible sent messages.")
                        menu("Sent messages",list.map { it.address+" · "+Instant.ofEpochMilli(it.time).atZone(ZoneId.systemDefault()).format(fmt)+"\n"+it.subject }) { i ->
                            val p=list[i]
                            confirmLink(g,p.thread,p.id,p.address,p.subject.ifBlank { "Our discussion" })
                        }
                    }
                }.start()
            })
    }
    private fun confirmLink(g:Goal?,thread:String,anchor:String,address:String,subject:String) {
        val link=runCatching { Link(thread,anchor) }.getOrNull() ?: return toast("Invalid thread metadata")
        val n=(g ?: Goal(subject,GoalRules.checks,LocalDateTime.now().plusDays(1).withNano(0).withSecond(0),conditional=true))
            .copy(link=link,to=address,stage=Stage.WAIT).log("Linked Gmail message")
        show(dialog("Track this thread?").setMessage(address+"\n"+subject+"\n\nSave thread and message identifiers and this address in encrypted Goals. A fresh USB check is required before approval.")
            .setPositiveButton("Link") { _,_ ->
                if(ready()) {
                    if (g==null) edit(null,n) else change(g,n)
                }
            })
    }
    private fun checkThread(g:Goal) {
        val link=g.link ?: return
        val pin=input("10-digit pairing code").apply { inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        show(dialog("Check thread").setMessage("On your trusted laptop run python tools/gmail_usb.py --check-thread and sign into the same account. Check all available mail in this thread after the selected message.")
            .setView(pin).setPositiveButton("Check") { _,_ ->
                val code=pin.text.toString().trim()
                if(!ready() || !code.matches(Regex("[0-9]{10}"))) return@setPositiveButton toast("Enter the 10-digit code")
                stop()
                val stamp=ticket
                toast("Checking Gmail thread…")
                Thread {
                    val next=runCatching { g.checked(MailImport.checkThread(code,link.thread,link.anchor)) }
                        .getOrElse { g.copy(stage=Stage.BLOCKED,index=0).log("Unable to verify thread. Check account, USB and pairing code.") }
                    host.runOnUiThread {
                        if (ticket!=stamp || !ready() || !save(g,next)) return@runOnUiThread
                        if(next.stage==Stage.APPROVE) {
                            verified=next
                            until=SystemClock.elapsedRealtime()+120000L
                            review(next)
                        } else detail(next)
                    }
                }.start()
            })
    }
    private fun review(g:Goal) {
        if (verified!=g || SystemClock.elapsedRealtime()>=until) { checkThread(g); return }
        val body=input("Draft",g.draft)
        val subject="Follow-up on "+SecretaryRules.topic(g.title)
        val d=show(dialog("Review follow-up").setMessage("No later messages found at last check. Verify the recipient. Opens a new Gmail compose screen.\n\nTo · "+g.to+"\n"+subject)
            .setView(body).setPositiveButton("Review",null))
        d.getButton(-1).setOnClickListener {
            val text=body.text.toString().trim()
            if (text.length !in 1..5000 || !android.util.Patterns.EMAIL_ADDRESS.matcher(g.to).matches()) {
                toast("Check the linked address and draft length"); return@setOnClickListener
            }
            val saved=g.copy(draft=text)
            if (!save(g,saved)) return@setOnClickListener
            verified=saved
            d.dismiss()
            show(dialog("Approve Gmail handoff?").setMessage("To · "+saved.to+"\n"+subject+"\n\n"+text+"\n\nSend manually. Record the outcome in Goals.")
                .setPositiveButton("Open Gmail") { _,_ ->
                    if(!ready()) return@setPositiveButton
                    if(verified!=saved || SystemClock.elapsedRealtime()>=until) { checkThread(saved); return@setPositiveButton }
                    val intent=Intent(Intent.ACTION_SENDTO,Uri.parse("mailto:"+Uri.encode(saved.to,"@")+"?subject="+Uri.encode(subject)+"&body="+Uri.encode(text)))
                        .setPackage(OfficeRules.GMAIL).putExtra(Intent.EXTRA_EMAIL,arrayOf(saved.to))
                        .putExtra(Intent.EXTRA_SUBJECT,subject).putExtra(Intent.EXTRA_TEXT,text)
                    val n=saved.copy(stage=Stage.HANDOFF,index=3,draft="",notified=false).log("Approved Gmail handoff · sending unverified")
                    if (save(saved,n)) {
                        stop()
                        runCatching { host.startActivity(intent) }.onFailure {
                            change(n,saved.log("Unable to open Gmail. Check the app and recheck the thread."))
                        }
                    }
                })
        }
    }
}
