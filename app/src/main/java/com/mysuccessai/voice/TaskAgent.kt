package com.mysuccessai.voice

import android.app.*
import android.os.SystemClock
import android.view.WindowManager
import android.widget.*
import java.time.LocalDateTime

internal class TaskAgent(private val host:MainActivity,private val answer:(String)->Unit,
                         private val confirm:(String,()->Unit)->Boolean) {
    private val store=MemoryStore(host)
    private var generation=0
    private var panel:AlertDialog?=null
    private fun ready()= !host.isFinishing && !host.isDestroyed && host.phoneReady() &&
        !host.getSystemService(KeyguardManager::class.java).isDeviceLocked && Workflows.progress()==null
    fun pause() { generation++; panel?.dismiss(); panel=null }
    private fun show(builder:AlertDialog.Builder) {
        panel=builder.create().also {
            it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            it.show()
        }
    }
    fun compose() {
        if(!ready()) {
            Toast.makeText(host,"Select Phone commands and enable Commands in Setup.",Toast.LENGTH_LONG).show()
            return
        }
        val input=EditText(host).apply {
            hint=TaskPlan.example
            minLines=4
            isSaveEnabled=false
            importantForAutofill=android.view.View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        val dialog=AlertDialog.Builder(host).setTitle("Multi-step assistant")
            .setMessage("Enter 2–8 steps. Separate them with commas or “then”. Use missed calls, WhatsApp, SMS, email, pending tasks or timed reminders.")
            .setView(input).setNegativeButton("Cancel",null).setNeutralButton("Example",null).setPositiveButton("Review",null)
        show(dialog)
        val d=panel!!
        d.getButton(-3).setOnClickListener { input.setText(TaskPlan.example) }
        d.getButton(-1).setOnClickListener {
            val plan=TaskPlan.parse(input.text.toString(),LocalDateTime.now())
            if(plan==null) input.error="Check every step and include a time for each reminder."
            else { d.dismiss(); review(plan,false) }
        }
    }
    fun handle(raw:String):Boolean {
        if(Dialogue.clean(raw) in setOf("open multi-step assistant","multi-step assistant","open task planner")) {
            compose()
            return true
        }
        if(!TaskPlan.candidate(raw)) return false
        val plan=TaskPlan.parse(raw,LocalDateTime.now())
        if(plan==null) answer("I couldn't verify every step. Nothing ran. Try Tools → Multi-step assistant.")
        else review(plan,true)
        return true
    }
    private fun review(plan:List<PlanItem>,voice:Boolean) {
        if(!ready()) return
        val ticket=++generation
        val started=SystemClock.elapsedRealtime()
        val text=plan.mapIndexed { i,p-> (i+1).toString()+". "+p.label }.joinToString("\n")
        val run={
            if(ticket==generation && ready()) {
                generation++
                if(SystemClock.elapsedRealtime()-started>60000) answer("Plan expired. Please try again.")
                else execute(plan)
            }
        }
        if(voice && confirm("Review these steps. $text. Run all? Say yes or cancel.",run)) return
        show(AlertDialog.Builder(host).setTitle("Review all steps")
            .setMessage(text+"\n\nUses available previews. Reminders are saved locally. No messages or calls will be sent.")
            .setNegativeButton("Cancel",null).setPositiveButton("Run all") { _,_->run() })
    }
    private fun execute(plan:List<PlanItem>) {
        val lines=mutableListOf<String>()
        for((i,p) in plan.withIndex()) {
            if(!ready()) return
            val report=runCatching { step(p) }.getOrElse {
                if(p.task!=null) "Could not verify. Check Memory before retrying." else "Unavailable. Please try again."
            }
            lines.add((i+1).toString()+". "+p.label+"\n"+report)
        }
        if(ready()) answer(lines.joinToString("\n\n"))
    }
    private fun step(p:PlanItem):String {
        val now=LocalDateTime.now()
        return when(p.source) {
            PlanSource.CALLS -> {
                val names=CallStore(host).rows().filter { it.missed }.map { it.name }
                TaskPlan.digest(names,"No captured missed calls.")+
                    if(CallListener.connected) "" else " Notification access is disconnected."
            }
            PlanSource.MAIL,PlanSource.WHATSAPP,PlanSource.SMS -> {
                val mail=p.source==PlanSource.MAIL
                val prefs=if(mail) MailStore.prefs(host) else MessageFeed.prefs(host)
                if(!prefs.getBoolean("enabled",false)) return "Enable previews in Inbox."
                if(!CallListener.connected) return "Notification access is disconnected."
                val rows=if(mail) MailStore.rows() else MessageFeed.rows(if(p.source==PlanSource.SMS) InboxView.SMS else InboxView.WHATSAPP)
                val lines=rows.filter { !it.dismissed && (!p.important ||
                    if(mail) OfficeRules.priority(it.title+" "+it.body) else it.important) }.mapNotNull {
                    val content=if(mail) it.subject.ifBlank { it.body.substringBefore('\n') } else it.body
                    val line=it.title+" — "+content
                    if(if(mail) OfficeRules.sensitive(line) else MessageRules.sensitive(line)) null else line
                }
                TaskPlan.digest(lines,"No matching previews available.")
            }
            PlanSource.TASKS -> TaskPlan.digest(store.read().filter { it.kind==Kind.TASK && !it.done }
                .sortedBy { it.due ?: LocalDateTime.MAX }.map { it.description(now) },"No pending tasks.")
            PlanSource.REMINDER -> {
                val task=requireNotNull(p.task)
                if(task.due!!<=now) return "Time passed. Not saved."
                val rows=store.read()
                if(TaskPlan.duplicate(task,rows)) return "Already saved."
                if(!store.notificationsReady()) return "Enable reminder notifications first. Not saved."
                store.write(listOf(task)+rows)
                if(store.read().any { it.id==task.id && it.due==task.due && it.text==task.text }) "Saved. Android may delay the alert."
                else "Save unverified. Check Memory."
            }
        }
    }
}
