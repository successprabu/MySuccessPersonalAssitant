package com.mysuccessai.voice

import android.app.*
import android.content.*
import android.media.AudioManager
import android.os.*
import android.view.*
import android.widget.*

class Workflows(private val host:Activity,private val status:(String)->Unit,private val enabled:()->Boolean,
                private val ask:(String,()->Unit)->Boolean) {
    companion object {
        private var active:Workflows?=null
        fun progress()=active?.let { "Workflow · step "+(it.index+1)+" of "+it.steps.size }
        fun cancelScreen() { active?.stop("Cancelled") }
    }
    private val handler=Handler(Looper.getMainLooper())
    private val store=MemoryStore(host)
    private var steps=emptyList<FlowStep>()
    private var apps=emptyMap<Int,String>()
    private var index=0
    private var target:ScreenControl.Target?=null
    private var outside=false
    private var wake:WakeService?=null
    private var deadline=0L
    private var last="No workflow run this session."
    private fun now()=SystemClock.elapsedRealtime()
    private fun unlocked()= !host.isDestroyed && !host.isFinishing &&
        host.getSystemService(PowerManager::class.java).isInteractive &&
        !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    private fun ready()=unlocked() && enabled() &&
        host.getSystemService(AudioManager::class.java).mode==AudioManager.MODE_NORMAL &&
        (wake==null || wake===WakeService.current)
    private fun dialog(title:String)=AlertDialog.Builder(host).setTitle(title).setNegativeButton("Cancel",null)
    private fun show(builder:AlertDialog.Builder):AlertDialog {
        val d=builder.create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(unlocked()) d.show()
        return d
    }
    private fun message(s:String) {
        status(s)
        if(unlocked()) Toast.makeText(host,s,Toast.LENGTH_LONG).show()
    }
    private fun saved()=runCatching { store.workflows() }.getOrElse { message("Cannot read saved workflows."); null }
    private fun write(old:Routine?,new:Routine?):Boolean=runCatching {
        if(!unlocked()) return false
        val rows=store.workflows()
        check(old==null || old in rows)
        val others=rows.filterNot { it==old }
        if(new!=null && others.any { it.name.equals(new.name,true) }) {
            message("Choose a different workflow name."); return false
        }
        store.workflows(listOfNotNull(new)+others)
        true
    }.getOrElse { message("Could not update workflows."); false }
    fun menu() {
        if(!unlocked()) return
        if(active!=null) {
            show(dialog(progress().orEmpty()).setPositiveButton("Stop workflow") { _,_ -> cancelScreen() })
            return
        }
        val list=saved() ?: return
        val options=listOf("Create workflow","Example · YouTube search","Example · Quiet time","Choose screen apps","Last result")
        show(dialog("Workflows").setItems((options+list.map { it.name }).toTypedArray()) { _,i ->
            if(unlocked()) when(i) {
                0 -> edit()
                1 -> edit(template=Routine("Find music","Open YouTube\nTap Search\nSearch for Tamil songs"))
                2 -> edit(template=Routine("Quiet time","Pause music\nSet volume to 20 percent"))
                3 -> ScreenControl.configure(host)
                4 -> show(dialog("Latest run").setMessage(last))
                else -> {
                    val row=list[i-options.size]
                    show(dialog(row.name).setMessage(row.script)
                        .setPositiveButton("Review") { _,_ -> review(row.script,false) }
                        .setNeutralButton("Edit") { _,_ -> edit(row) })
                }
            }
        })
    }
    private fun field(h:String,value:String)=EditText(host).apply {
        hint=h; setText(value); isSaveEnabled=false
        importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }
    private fun edit(old:Routine?=null,template:Routine?=old) {
        val name=field("Workflow name",template?.name.orEmpty()).apply { isSingleLine=true }
        val script=field("Open YouTube\nTap Search\nSearch for travel videos",template?.script.orEmpty()).apply { minLines=4 }
        val box=LinearLayout(host).apply {
            orientation=LinearLayout.VERTICAL; setPadding(32,12,32,10)
            addView(name); addView(script)
            addView(TextView(host).apply {
                text="2–8 steps, one per line or separated by then. Media and volume go first. Use exact app names. For taps, scrolling or switching apps, start Hands-free and choose apps in Screen controls. Search fills an empty field only. Keep private data out of searches."
            })
        }
        val b=dialog("Edit workflow").setView(ScrollView(host).apply { addView(box) }).setPositiveButton("Save",null)
        if(old!=null) b.setNeutralButton("Delete") { _,_ ->
            show(dialog("Delete "+old.name+"?").setPositiveButton("Delete") { _,_ -> if(write(old,null)) menu() })
        }
        val d=show(b)
        d.getButton(-1)?.setOnClickListener {
            val row=Routine(name.text.toString().trim(),script.text.toString().trim())
            if(!row.name.matches(Regex("""[\p{L}\p{M}\d -]{2,40}"""))) { name.error="Use 2–40 letters, numbers, spaces or hyphens"; return@setOnClickListener }
            runCatching { WorkflowRules.parse(row.script) }.onFailure { script.error=it.message; return@setOnClickListener }
            if(write(old,row)) { d.dismiss(); message("Saved. Say run workflow "+row.name) }
        }
    }
    fun handle(raw:String):Boolean {
        val text=raw.trim().trimEnd('!','?','.')
        val s=text.lowercase()
        when {
            s in setOf("cancel workflow","stop workflow","cancel steps") -> if(active!=null) cancelScreen() else message("No workflow running.")
            active!=null -> { cancelScreen(); message("Workflow stopped. Repeat the new command.") }
            s in setOf("workflows","open workflows","my workflows","show workflows","run workflow") -> menu()
            s in setOf("create workflow","new workflow","add workflow") -> edit()
            s=="workflow status" -> message(last)
            s.startsWith("run workflow ") -> {
                val row=saved()?.singleOrNull { it.name.equals(text.drop(13).trim(),true) }
                if(row==null) message("No exact workflow name. Open Workflows to check.") else review(row.script,true)
            }
            WorkflowRules.inline(text) -> review(text,true)
            else -> return false
        }
        return true
    }
    private fun resolve(plan:List<FlowStep>):Map<Int,String> {
        val pm=host.packageManager
        val entries=pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
            .map { DeviceRules.labelKey(it.loadLabel(pm).toString()) to it.activityInfo.packageName }.distinct()
        val result=mutableMapOf<Int,String>()
        var external=false
        plan.forEachIndexed { i,step ->
            if(step is FlowStep.Launch) {
                val key=DeviceRules.labelKey(step.name)
                val pkg=entries.filter { it.first==key }.singleOrNull()?.second
                require(pkg!=null && pkg!=host.packageName && pm.getLaunchIntentForPackage(pkg)!=null) {
                    "Step "+(i+1)+" needs one exact installed app name."
                }
                if(external || i<plan.lastIndex) {
                    require(WakeService.current!=null && ScreenControl.active!=null && ScreenControl.permits(host,pkg)) {
                        "Start Hands-free and allow "+step.name+" under Setup → Screen controls."
                    }
                }
                external=true
                result[i]=pkg
            }
            if(step is FlowStep.Control && step.action.op==Op.HOME) require(VoiceNavigation.active!=null) {
                "Enable Voice navigation to return home."
            }
        }
        return result
    }
    private fun review(script:String,voice:Boolean) {
        if(!unlocked() || !enabled()) return message("Enable Phone commands to run workflows.")
        val plan=runCatching { WorkflowRules.parse(script) }.getOrElse { message(it.message ?: "Check workflow."); return }
        val resolved=runCatching { resolve(plan) }.getOrElse { message(it.message ?: "App unavailable."); return }
        val description=plan.mapIndexed { i,item -> (i+1).toString()+". "+WorkflowRules.label(item) }
        val approve={
            if(unlocked() && enabled() && active==null && runCatching { resolve(plan)==resolved }.getOrDefault(false)) {
                steps=plan; apps=resolved; index=0; outside=false; target=null
                wake=WakeService.current
                deadline=now()+45000L
                active=this
                post(350) { next() }
            } else message("Nothing started. Check apps and permissions.")
        }
        if(voice && description.joinToString().length<=180 &&
            ask(description.joinToString(". ")+". Run these steps? Say yes or no.",approve)) return
        show(dialog("Review all steps").setMessage(description.joinToString("\n")+
            "\n\nAlready completed steps cannot be undone automatically.").setPositiveButton("Run") { _,_ -> approve() })
    }
    private fun stop(reason:String,complete:Boolean=false) {
        if(active!==this) return
        handler.removeCallbacksAndMessages(null)
        active=null
        last=if(complete) reason else "$reason · stopped at step "+(index+1)+" of "+steps.size
        steps=emptyList(); apps=emptyMap(); outside=false; target=null
        wake?.flowChanged()
        wake=null
        if(!host.isDestroyed) message(last)
    }
    fun paused() { if(!outside) stop("Left assistant") }
    fun destroy() { stop("Assistant closed") }
    private fun post(delay:Long,run:()->Unit) {
        handler.postDelayed({
            if(active!==this) return@postDelayed
            runCatching {
                if(!ready() || now()>deadline || (!outside && !host.hasWindowFocus())) stop("Session interrupted")
                else run()
            }.onFailure { stop("Action unavailable") }
        },delay)
    }
    private fun done() {
        if(index==steps.lastIndex) {
            wake?.extendShortcuts()
            stop("Workflow finished · "+steps.size+" requests issued",true)
        } else {
            index++
            post(650) { next() }
        }
    }
    private fun awaitApp(pkg:String,end:Long,seen:ScreenControl.Target?=null) {
        val current=ScreenControl.active?.target()
        if(current!=null && current.pkg==pkg && current==seen) {
            target=current
            done()
        } else if(now()>=end) stop("Expected app unavailable")
        else post(200) { awaitApp(pkg,end,current) }
    }
    private fun waitOnScreen(end:Long) {
        if(outside && ScreenControl.active?.target()!=target) return stop("Screen changed during wait")
        val left=end-now()
        if(left<=0) done() else post(minOf(200L,left)) { waitOnScreen(end) }
    }
    private fun next() {
        wake?.flowChanged()
        status(progress().orEmpty())
        val screen=ScreenControl.active
        if(outside && (target==null || screen?.target()!=target)) return stop("Screen changed")
        when(val step=steps[index]) {
            is FlowStep.Wait -> waitOnScreen(now()+step.seconds*1000L)
            is FlowStep.Launch -> {
                val pkg=apps.getValue(index)
                val intent=host.packageManager.getLaunchIntentForPackage(pkg) ?: return stop("App unavailable")
                if(intent.component?.packageName!=pkg) return stop("Unexpected app")
                if(outside) {
                    if(screen?.launchFrom(requireNotNull(target),intent)!=true) return stop("App switch unavailable")
                } else {
                    outside=true
                    host.startActivity(intent)
                }
                if(index==steps.lastIndex && target==null) done()
                else post(300) { awaitApp(pkg,now()+5000L) }
            }
            is FlowStep.Control -> {
                val a=step.action
                when(a.op) {
                    in WorkflowRules.media -> {
                        if(a.op==Op.VOLUME) {
                            val audio=host.getSystemService(AudioManager::class.java)
                            if(audio.isVolumeFixed) return stop("Volume is fixed")
                            val stream=AudioManager.STREAM_MUSIC
                            audio.setStreamVolume(stream,(audio.getStreamMaxVolume(stream)*a.arg.toInt()+50)/100,0)
                        } else if(!DeviceControls.media(host,a.op)) return stop("Media unavailable")
                        done()
                    }
                    Op.MAP,Op.WIFI,Op.BLUETOOTH -> {
                        outside=true
                        stop(DeviceControls.apply(host,a),true)
                    }
                    Op.HOME -> if(VoiceNavigation.active?.navigate(true)==true) done() else stop("Home unavailable")
                    in WorkflowRules.screen -> control(a,now()+2800)
                    else -> stop("Unsupported step")
                }
            }
        }
    }
    private fun control(action:DeviceAction,end:Long) {
        val service=ScreenControl.active ?: return stop("Screen controls disabled")
        val expected=target ?: return stop("No target")
        if(service.target()!=expected) return stop("Screen changed")
        if(service.perform(expected,action)) done()
        else if(now()<end && action.op==Op.SEARCH) post(250) { control(action,end) }
        else stop("No unique supported control")
    }
}
