package com.mysuccessai.voice

import android.Manifest
import java.util.Locale
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.*
import android.view.*
import android.widget.*

class MainActivity : Activity() {
    private lateinit var hands: HandsFree
    fun phoneReady()=mode==Mode.PHONE && commands.isChecked
    fun confirmFollowUpCall()=hands.extraTurn() || (WakeService.current?.extended==true && spoken.isChecked)
    fun contactAlias(name:String)=personal.aliases(name).singleOrNull()
    fun nameCorrection(heard:String,saved:String)=personal.suggest(heard,saved)
    fun remindReply(label:String,minutes:Long)=personal.remindReply(label,minutes)
    fun wakeCommand() = editor?.isShowing!=true && confirmation==null && hands.wake()
    fun wakeStatus() {
        hands.render()
        if (status.text == "Starting offline listener…") status.text = "Wait for Say Hey Success"
    }
    fun wakeStopped(reason: String?) {
        if (confirming && engine!=null) finishSession("Action cancelled")
        dropPrompt()
        hands.stopped(reason)
    }
    private val proactive by lazy {
        Proactive(this,personal,{ key ->
            when(key) {
                Focus.CALLS -> calls.dashboard()
                Focus.MESSAGES -> messages.show(InboxView.ALL)
                Focus.DATES -> personal.dates()
                Focus.WORK -> personal.planner()
            }
        },{ secretary.open(Desk.NEXT) })
    }
    private val taskAgent by lazy {
        TaskAgent(this,{ showPage(1); clear.isEnabled=true; privateAnswer(it) }) { prompt,run ->
            askChoice(prompt,1,explicitYes=true) { run() }
        }
    }
    private val workflows by lazy {
        Workflows(this,{ status.text=it },{ phoneReady() }) { prompt,run ->
            askChoice(prompt,1,explicitYes=true) { run() }
        }
    }
    private val life by lazy { Life(this,personal,agenda,::privateAnswer) }
    private val business by lazy { Business(this,secretary,personal,localAI,::privateAnswer) }
    private val goals by lazy { Goals(this,mail,personal,secretary,localAI,::privateAnswer) }
    private val secretary by lazy { Secretary(this,agenda,personal,mail,localAI,::privateAnswer) }
    private val localAI by lazy {
        OnPhone(this,{ showPage(1); clear.isEnabled=true; privateAnswer(it) },
            { showPage(1); status.text=it },{ personal.dashboard() })
    }
    fun resetLocal() { clearChat(); status.text="Local conversation cleared" }
    private val personal by lazy {
        Personal(this,agenda,{ tamil },{ mode },{ privateAnswer(it) }) { question, facts ->
            if (mode != Mode.PHONE) runChat(question,MemoryRules.payload(model,question,facts,tamil),true)
        }
    }
    private fun privateAnswer(text: String) {
        answer(text,false)
        if (!spoken.isChecked) return
        val speaker = tts ?: return
        val lang = if (tamil) "ta" else "en"
        val offline = speaker.voices?.firstOrNull { it.locale.language==lang && !it.isNetworkConnectionRequired }
        if (offline != null && speaker.setVoice(offline)==android.speech.tts.TextToSpeech.SUCCESS)
            speaker.speak(text,android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"memory")
        else status.text = "Install an offline voice to hear personal answers."
    }
    private val agenda by lazy { Agenda(this, { tamil }, { answer(it) }) }
    private val mail by lazy { Mail(this,agenda,messages,{ tamil },{ answer(it) }) }
    private val messages by lazy {
        Messages(this, { tamil }, { answer(it) }, { tts }, { mode }, { model }, { key })
    }
    private val calls by lazy {
        Calls(this, { answer(it) }, { actions.run(Command.Person(it,true)) })
    }
    private val actions by lazy { PhoneActions(this) { message ->
        status.text = message
        if (message.startsWith("Permission denied")) settings.visibility = View.VISIBLE
    } }
    private lateinit var directSwitch: Switch
    private lateinit var commands: Switch
    private var tts: android.speech.tts.TextToSpeech? = null
    private var speechReady = false
    private lateinit var spoken: Switch
    private lateinit var modeButton: Button
    private lateinit var reply: TextView
    private var mode = Mode.PHONE
    private var model = ""
    private var key = ""
    private val chat = Conversation()
    private var request: ChatRequest? = null

    private lateinit var stage: VoiceStage
    private val assistant by lazy {
        AssistantActions(this,messages,{ tts },{ spoken.isChecked },{ hands.spokenReply() }) {
            answer(it,false)
            clear.isEnabled = true
        }
    }

    private fun stopReply() {
        assistant.cancel()
        tts?.stop()
        request?.cancel()
        request = null
    }

    private fun clearChat() {
        lastFact=null
        resetHeard()
        dropPrompt()
        stopReply()
        assistant.clear()
        localAI.clear()
        personal.forgetSuggestion()
        chat.clear()
        transcript.text = ""
        reply.text = ""
        reply.visibility = View.GONE
        clear.isEnabled = false
    }

    private var readQueued = false
    private fun answer(text: String, read: Boolean = true) {
        readQueued = false
        reply.text = text
        reply.visibility = View.VISIBLE
        if (!read || !spoken.isChecked) return
        val speaker = tts ?: return
        val lang = Locale.forLanguageTag(if (tamil) "ta-IN" else "en-IN")
        if (!speechReady || speaker.setLanguage(lang) < 0 ||
            speaker.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"reply") < 0)
            status.text = "Text only • Check the phone’s speech voice for this language."
        else { readQueued = true; hands.spokenReply() }
    }

    private var leftAt = -1L
    private var editor: android.app.AlertDialog? = null

    private fun endSession() {
        pendingStart = false
        hands.stop()
        if (engine != null) finishSession("Stopped")
        actions.reset()
        clearChat()
        key = ""
        model = ""
        mode = Mode.PHONE
        modeButton.text = mode.title + "  ▾"
        commands.visibility = View.VISIBLE
        choose(tamil)
        status.text = "Session ended"
    }

    private val choiceStore by lazy { MemoryStore(this) }
    private var learned:PersonalChoices?=null
    private fun choices():PersonalChoices? {
        if(!prefs.getBoolean("learnChoices",false)) return null
        return learned ?: runCatching { choiceStore.readChoices() }.getOrNull()?.also { learned=it }
    }
    private fun extendedLearning()=prefs.getBoolean("learnChoices",false) && prefs.getBoolean("learnPatterns",false)
    private fun canLearn()= !isFinishing && !isDestroyed &&
        !getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked
    private fun persistChoices(history:PersonalChoices):Boolean = runCatching {
        choiceStore.saveChoices(history)
        true
    }.getOrElse {
        learned=null
        status.text="Couldn't save learning changes."
        false
    }
    fun rememberChoice(heard:String,name:String,method:String="Phone") {
        if(!canLearn()) return
        val history=choices() ?: return
        history.add(heard,name,if(heard.isEmpty()) "" else method,
            if(extendedLearning()) java.time.LocalDateTime.now() else null)
        persistChoices(history)
    }
    fun rememberApp(pkg:String) {
        if(!canLearn() || !extendedLearning() || pkg==packageName) return
        val history=choices() ?: return
        val label=runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg,0)).toString() }.getOrNull() ?: return
        history.add("",label,pkg,java.time.LocalDateTime.now(),app=true)
        persistChoices(history)
    }
    private fun openLearnedApp(entry:PersonalChoices.Entry) {
        if(!canLearn() || !extendedLearning() || entry.kind!="app" || engine!=null ||
            confirming || confirmation!=null || choices()?.entries()?.none { it.key==entry.key }!=false) return
        val intent=packageManager.getLaunchIntentForPackage(entry.method)
        if(intent==null || intent.component?.packageName!=entry.method ||
            runCatching { startActivity(intent) }.isFailure) {
            status.text="App unavailable. Review Personal learning."
        } else rememberApp(entry.method)
    }
    private fun learningMenu() {
        if(!canLearn() || engine!=null || confirming || confirmation!=null) return
        hands.reset()
        stopReply()
        val history=choices()
        if(history==null) {
            status.text=if(prefs.getBoolean("learnChoices",false)) "Unable to unlock personal learning." else "Enable Learn frequent contacts and tools in Setup first."
            Toast.makeText(this,status.text,Toast.LENGTH_LONG).show()
            return
        }
        val entries=history.entries()
        fun title(e:PersonalChoices.Entry)=when(e.kind) {
            "tool" -> HomeProfile.tools[e.name] ?: e.name
            "app" -> "App · "+e.name
            else -> e.name
        }
        fun dialog(name:String)=android.app.AlertDialog.Builder(this).setTitle(name).setNegativeButton("Close",null)
        fun show(builder:android.app.AlertDialog.Builder) {
            builder.create().also {
                it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                it.show()
            }
        }
        val controls=listOf(if(extendedLearning()) "Learning settings" else "Enable app and routine learning",
            "Relationships and pronunciations","Review last name correction","Clear learned history")
        val labels=entries.map { e ->
            val method=if(e.kind=="person") history.preferred(e.name) else null
            title(e)+" · "+history.count(e)+(method?.let { " · $it" } ?: "")
        }
        show(dialog("Personal learning").setItems((controls+labels).toTypedArray()) { _,i ->
            if(!canLearn() || choices()!==history) return@setItems
            when(i) {
                0 -> show(dialog("Learn apps and routines?").setMessage(
                    "Use app names and package IDs opened through PA, selected call methods, day and time period. Keep up to 60 choices encrypted on this phone. Show suggestions on Home. Turning this option off also clears learned history. Saved aliases and reminders are separate.")
                    .setPositiveButton(if(extendedLearning()) "Disable and clear" else "Enable") { _,_ ->
                        if(canLearn()) {
                            val enable=!extendedLearning()
                            if(enable || persistChoices(PersonalChoices())) {
                                prefs.edit().putBoolean("learnPatterns",enable).apply()
                                learned=null
                                refreshHome()
                                Toast.makeText(this,"Learning preferences updated",Toast.LENGTH_SHORT).show()
                            }
                        }
                    })
                1 -> personal.relationships()
                2 -> personal.teachName()
                3 -> show(dialog("Clear all learned choices?").setMessage("Learning remains enabled. Saved relationships, aliases and reminders stay unchanged.")
                    .setPositiveButton("Clear") { _,_ ->
                        if(canLearn() && persistChoices(PersonalChoices())) { learned=null; refreshHome() }
                    })
                else -> {
                    val e=entries[i-controls.size]
                    val info=mutableListOf("Selected "+history.count(e)+" times in recent history.")
                    if(e.kind=="person") {
                        history.preferred(e.name)?.let { info.add("Usual method · $it") }
                        val corrections=history.corrections(e)
                        if(corrections.isNotEmpty()) info.add("Previously heard · "+corrections.take(4).joinToString(", "))
                    }
                    if(e.kind=="app") info.add(e.method)
                    val detail=dialog(title(e)).setMessage(info.joinToString("\n"))
                        .setPositiveButton("Forget") { _,_ ->
                            if(canLearn() && choices()===history) {
                                history.forget(e)
                                persistChoices(history)
                                refreshHome()
                            }
                        }
                    if(e.kind=="person" && history.corrections(e).isNotEmpty())
                        detail.setNeutralButton("Review alias") { _,_ ->
                            if(canLearn()) personal.reviewAlias(history.corrections(e).first(),e.name)
                        }
                    show(detail)
                }
            }
        })
    }
    private fun usualContact(raw:String):Boolean {
        val match=Regex("""(?:contact|call) (.+) (?:as usual|the usual way)""").matchEntire(NaturalLanguage.normalize(raw)) ?: return false
        val name=Dialogue.contact(match.groupValues[1])
        if(name==null) {
            answer("Please say one full contact name.")
            return true
        }
        val target=contactAlias(name) ?: name
        val method=if(extendedLearning()) choices()?.preferred(target) else null
        val route=Command.WhatsApp.entries.firstOrNull { it.label==method }
        if(route==Command.WhatsApp.CHAT && NaturalLanguage.normalize(raw).startsWith("call ")) {
            answer("Your usual choice is a chat. Please specify phone, WhatsApp audio or video.")
        } else if(method!="Phone" && route==null) {
            answer("No clear preference yet. Say phone call, WhatsApp call or chat with the full name.")
        } else {
            actions.run(Command.Person(target,true,route),allowDirect=false)
        }
        return true
    }
    fun rankChoices(name:String,rows:List<Pair<String,String>>)=choices()?.rank(name,rows) ?: rows

    private fun privacy() {
        val options = arrayOf("End session on return after 5 minutes away",
            "Require on-device speech recognition (Android 12+)",
            "Tanglish · Tamil and English switching with on-device packs (Android 14+)",
            "Allow longer pauses in phone commands",
            "Phone conversation · 16 follow-ups instead of 8 on next wake")
        val keys = arrayOf("expire", "offlineSpeech","mixed","longPause","longTurns")
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Privacy • " + mode.title)
            .setMultiChoiceItems(options, BooleanArray(keys.size) { prefs.getBoolean(keys[it],keys[it]=="longPause") }) { _,i,on ->
                prefs.edit().putBoolean(keys[i],on).apply()
            }
            .setPositiveButton("Done",null)
            .setNeutralButton("Permissions") { _,_ -> settings.performClick() }
            .setNegativeButton("End session") { _,_ -> endSession() }
            .create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
    }

    private var candidates=emptyList<String>()
    private lateinit var heardButton:Button
    private fun resetHeard() {
        candidates=emptyList()
        if(::heardButton.isInitialized) heardButton.visibility=View.GONE
    }
    private fun reviewHeard() {
        if(engine!=null || candidates.isEmpty() || confirming) return
        val lines=candidates
        hands.reset()
        stopReply()
        editor=android.app.AlertDialog.Builder(this).setTitle("What I heard · tap to edit")
            .setItems(lines.toTypedArray()) { _,i -> typeCommand(lines[i]) }
            .setNeutralButton("Teach name") { _,_ -> personal.teachName() }
            .setNegativeButton("Close",null).create().also {
                it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                it.show()
            }
    }
    private fun typeCommand(initial:String=transcript.text.toString()) {
        if (engine != null || localAI.busy || getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) return
        hands.reset()
        stopReply()
        val field = EditText(this).apply {
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setText(initial)
            setSelection(text.length)
        }
        editor = android.app.AlertDialog.Builder(this).setTitle(mode.title)
            .setView(field).setNegativeButton("Cancel",null)
            .setPositiveButton(if (mode != Mode.PHONE) "Ask" else if (commands.isChecked) "Run" else "Keep text") { _,_ ->
                val input = field.text.toString().trim()
                if (input.isNotEmpty() && engine == null && !getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) {
                    transcript.text = input
                    reply.visibility = View.GONE
                    clear.isEnabled = true
                    status.text = "Ready"
                    respond(input)
                }
            }.create().also {
                it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                it.show()
            }
    }

    private fun selectMode() {
        stopReply()
        val box = column().apply { setPadding(dp(20),dp(6),dp(20),dp(6)) }
        val list = Spinner(this)
        list.adapter = ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,Mode.values().map { it.title })
        val info = label("",15,primaryTextHex)
        val name = EditText(this).apply { hint = "Model name"; setSingleLine(); isSaveEnabled = false }
        val secret = EditText(this).apply {
            hint = "Ollama API key • session only"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setSingleLine()
        }
        for (view in listOf(list,info,name,secret)) box.addView(view,-1,-2)
        fun configure(choice: Mode) {
            name.visibility = if (choice == Mode.PHONE) View.GONE else View.VISIBLE
            name.setText(if (mode == choice) model else choice.model)
            secret.visibility = if (choice == Mode.CLOUD) View.VISIBLE else View.GONE
            if (choice == Mode.CLOUD && key.isNotEmpty()) secret.hint = "Leave empty to keep this session’s key"
            info.text = when(choice) {
                Mode.PHONE -> "Run phone commands or ask for the time, date or battery level. No AI requests."
                Mode.USB -> "Send text and four recent exchanges to laptop Ollama. Connect USB and run adb reverse tcp:11434 tcp:11434 first. Use a downloaded model."
                Mode.CLOUD -> "Send text and four recent exchanges to ollama.com. Usage limits or charges may apply. Your key stays in memory until you leave this mode or close the activity."
            }
        }
        list.setSelection(mode.ordinal)
        configure(mode)
        list.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, i: Int, id: Long) = configure(Mode.values()[i])
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Assistant mode")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Start new session",null).setNegativeButton("Cancel",null).create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        dialog.getButton(-1).setOnClickListener {
            val choice = Mode.values()[list.selectedItemPosition]
            val selected = name.text.toString().trim()
            if (choice != Mode.PHONE && !selected.matches(Regex("[A-Za-z0-9._:/-]{1,100}"))) {
                name.error = "Enter a valid model name"
                return@setOnClickListener
            }
            val token = secret.text.toString().trim().ifBlank { key }
            if (choice == Mode.CLOUD && !token.matches(Regex("[!-~]{1,512}"))) {
                secret.error = "Enter your Ollama key"
                return@setOnClickListener
            }
            key = if (choice == Mode.CLOUD) token else ""
            mode = choice
            model = selected
            actions.reset()
            clearChat()
            modeButton.text = mode.title + "  ▾"
            commands.visibility = if (mode == Mode.PHONE) View.VISIBLE else View.GONE
            choose(tamil)
            status.text = if (mode == Mode.PHONE) "Tap the mic to speak" else "Chat only • Tap to ask"
            dialog.dismiss()
        }
    }

    private var promptId = 0
    private var confirming = false
    private var confirmation: ((String) -> Unit)? = null
    private fun dropPrompt() {
        promptId++
        confirmation = null
        confirming = false
    }

    fun repeatContact() {
        answer(if (tamil) "பெயர் புரியவில்லை. முழுப் பெயரை மீண்டும் சொல்லுங்கள்." else "No clear match. Please repeat the full name with the call command.")
    }

    // Only repeat public local facts, never replay commands or private notification contents.
    private var lastFact:String?=null
    private var factTime=0L
    private fun cancelDialogue() {
        lastFact=null
        dropPrompt()
        actions.reset()
        hands.reset()
        reply.visibility=View.GONE
        status.text=if(tamil) "ரத்து செய்யப்பட்டது" else "Cancelled"
    }

    private fun requestName(kind:Command.WhatsApp?,turn:Int=0) {
        val action=kind?.label ?: "Phone call"
        val prompt=if(tamil) "$action. யாருக்கு? முழுப் பெயரைச் சொல்லுங்கள்." else "$action. Who do you mean? Say the full name."
        if(turn>=3 || !askTurn(prompt) { words ->
            val name=Dialogue.contact(words)
            when {
                Dialogue.cancel(words) -> cancelDialogue()
                Dialogue.repeat(words) -> requestName(kind,turn+1)
                name!=null -> actions.run(Command.Person(name,true,kind))
                else -> cancelDialogue()
            }
        }) repeatContact()
    }

    fun missingContact(cmd:Command.Person) {
        if(cmd.call && phoneReady()) requestName(cmd.whatsapp) else repeatContact()
    }

    private fun reviewPerson(prompt:String,rows:List<Pair<String,String>>,kind:Command.WhatsApp?,
                             select:(Int)->Unit,turn:Int=0):Boolean {
        if(turn>=4) { cancelDialogue(); return true }
        fun again() {
            if(!reviewPerson(prompt,rows,kind,select,turn+1)) cancelDialogue()
        }
        return askTurn(prompt) { words ->
            val route=Dialogue.route(words)
            val corrected=Dialogue.correction(words)
            val choice=Dialogue.choice(words,rows.map { it.first })
            when {
                Dialogue.cancel(words) -> cancelDialogue()
                Dialogue.repeat(words) -> again()
                route!=null && rows.size==1 -> actions.run(Command.Person(rows.single().first,true,route.kind))
                route!=null -> {
                    val options=rows.mapIndexed { i,row -> "${i+1}. ${row.first}, ${row.second.takeLast(4)}" }.joinToString(". ")
                    if(!askTurn("Which one? $options") { answer ->
                        val index=Dialogue.choice(answer,rows.map { it.first })
                        if(index==null || Dialogue.cancel(answer)) cancelDialogue()
                        else actions.run(Command.Person(rows[index].first,true,route.kind))
                    }) cancelDialogue()
                }
                corrected!=null -> actions.run(Command.Person(corrected,true,kind))
                kind!=null && rows.size==1 && !IntentPlanner.approves(words) -> cancelDialogue()
                choice!=null -> select(choice)
                else -> cancelDialogue()
            }
        }
    }

    fun askWhatsApp(kind:Command.WhatsApp,rows:List<Pair<String,String>>,choose:(Int)->Unit):Boolean {
        val options=rows.mapIndexed { i,(name,n) ->
            val digits=n.filter(Char::isDigit).takeLast(4).toList().joinToString(" ")
            (if(rows.size>1) "${i+1}. " else "")+"$name, $digits"
        }.joinToString(". ")
        val question=if(rows.size==1) "Say yes or no." else "Say the number or cancel."
        return reviewPerson("${kind.label}. $options. $question",rows,kind,choose)
    }

    fun askContact(rows: List<Pair<String,String>>, select: (Int) -> Unit): Boolean {
        val options = rows.mapIndexed { index, (name,n) ->
            val ending = n.filter(Char::isDigit).takeLast(4).toList().joinToString(" ")
            if (rows.size == 1) "$name, $ending" else "${index+1}. $name, $ending"
        }.joinToString(". ")
        val prompt = if (rows.size==1) {
            if (tamil) "$options அழைக்கவா? ஆம் அல்லது இல்லை." else "Did you mean $options? Say yes or no."
        } else if (tamil) "$options. எண்ணைச் சொல்லுங்கள்." else "$options. Say the number, or cancel."
        return reviewPerson(prompt,rows,null,select)
    }

    fun chooseApp(labels:List<String>,launch:(Int)->Unit):Boolean {
        val prompt=if (labels.size==1) "Open ${labels.first()}? Say yes or no."
            else labels.mapIndexed { i,l -> "${i+1}. $l" }.joinToString(". ")+". Say the number or cancel."
        return askTurn(prompt) { response ->
            val chosen=Dialogue.choice(response,labels)
            when {
                Dialogue.cancel(response) -> cancelDialogue()
                labels.size==1 && !IntentPlanner.approves(response) -> cancelDialogue()
                chosen!=null -> launch(chosen)
                else -> cancelDialogue()
            }
        }
    }

    private fun askChoice(prompt: String, count: Int, explicitYes: Boolean = false, select: (Int) -> Unit): Boolean {
        return askTurn(prompt) { response ->
            val i = if (explicitYes && !IntentPlanner.approves(response)) null else ContactMatch.selection(response,count)
            if (i == null) status.text = "Action cancelled" else select(i)
        }
    }

    private fun askTurn(prompt:String,onAnswer:(String)->Unit):Boolean {
        if (!hasWindowFocus() || !spoken.isChecked || !commands.isChecked || mode!=Mode.PHONE ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) return false
        val speaker = tts ?: return false
        val voice = speaker.voices?.firstOrNull { it.locale.language == (if (tamil) "ta" else "en") &&
            !it.isNetworkConnectionRequired } ?: return false
        if (speaker.setVoice(voice)!=0) return false
        answer(prompt,false)
        val turn = ++promptId
        confirmation = onAnswer
        status.text=if(tamil) "பதிலளிக்க மைக்கைத் தொடவும்" else "Tap the mic to interrupt and answer"
        hands.reset()
        val id = "contact-$turn"
        speaker.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(key: String?) {}
            override fun onError(key: String?) {
                if (key==id) runOnUiThread { if (promptId==turn) { dropPrompt(); hands.reset(); status.text="Speech failed. Action cancelled." } }
            }
            override fun onDone(key: String?) {
                if (key!=id) return
                mic.postDelayed({
                    if (turn!=promptId) return@postDelayed
                    if (!hasWindowFocus() || !commands.isChecked || getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) {
                        dropPrompt(); hands.reset(); return@postDelayed
                    }
                    confirming=true
                    hands.manual()
                },300)
            }
        })
        fun play() {
            if (turn==promptId && speaker.speak(prompt,android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,id)<0) {
                dropPrompt()
                hands.reset()
            }
        }
        val service = WakeService.current
        if (service!=null) service.pauseForCommand { play() } else play()
        mic.postDelayed({
            if (turn==promptId) {
                dropPrompt()
                if (engine!=null) finishSession("Action cancelled")
                hands.reset()
            }
        },30000)
        return true
    }

    private fun facts(steps: List<Step>) {
        val now = java.util.Date()
        val language = Locale.forLanguageTag(if (tamil) "ta-IN" else "en-IN")
        answer(steps.joinToString(". ") {
            when (it.skill) {
                Skill.TIME -> java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT,language).format(now)
                Skill.DATE -> java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL,language).format(now)
                Skill.BATTERY -> {
                    val n=getSystemService(android.os.BatteryManager::class.java)
                        .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    if (tamil) "பேட்டரி $n சதவீதம்" else "Battery $n percent"
                }
                else -> error("Unsupported fact")
            }
        })
    }

    private fun plan(input: String) {
        stopReply()
        val current=ChatRequest()
        request=current
        status.text="Checking with laptop… Tap mic to cancel"
        Thread {
            val result=runCatching {
                val raw=current.send(Mode.USB,IntentPlanner.payload(input),"")
                IntentPlanner.parse(input,raw)
            }
            runOnUiThread {
                if (current!==request || isDestroyed || isFinishing) return@runOnUiThread
                request=null
                if (!canReview() || !hasWindowFocus()) return@runOnUiThread
                status.text="Phone commands"
                val steps=result.getOrNull()
                if (steps==null) {
                    answer(if (result.isFailure) "Check your USB connection, adb reverse and gemma3:4b on the laptop."
                        else "I couldn't identify a supported action. Please rephrase.")
                    return@runOnUiThread
                }
                if (steps.all { it.skill in IntentPlanner.facts }) facts(steps)
                else review(steps.single())
            }
        }.start()
    }

    private fun canReview() = mode==Mode.PHONE && commands.isChecked && prefs.getBoolean("intentAI",false) &&
        !getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked

    private fun review(step: Step) {
        val deadline=android.os.SystemClock.elapsedRealtime()+30000
        fun approve() {
            if (!canReview() || android.os.SystemClock.elapsedRealtime()>=deadline) {
                status.text="Suggestion expired"
                return
            }
            val value=step.value
            when(step.skill) {
                Skill.CALL -> actions.run(Command.Person(value,true),allowDirect=true)
                Skill.APP -> assistant.run(Request.Launch(value))
                Skill.VIDEO -> assistant.run(Request.Video(value,false))
                Skill.WA,Skill.SMS -> assistant.priority(if (step.skill==Skill.WA) InboxView.WHATSAPP else InboxView.SMS)
                Skill.WA_DRAFT,Skill.SMS_DRAFT -> assistant.run(Request.Compose(step.skill==Skill.SMS_DRAFT,value))
                Skill.REPLY -> assistant.reply(value)
                else -> return
            }
        }
        val prompt=step.label + if (tamil) ". தொடரவா? ஆம் அல்லது இல்லை." else ". Proceed? Say yes or no."
        if (askChoice(prompt,1,explicitYes=true) { approve() }) return
        val dialog=android.app.AlertDialog.Builder(this).setTitle("Review laptop suggestion")
            .setMessage(step.label).setNegativeButton("Cancel",null)
            .setPositiveButton("Continue") { _,_ -> approve() }.create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        editor=dialog
        dialog.show()
    }

    private fun respond(raw: String, alternatives: List<String> = emptyList(), appAlternatives: List<String> = emptyList(), uncertain:Boolean=false) {
        if (mode==Mode.PHONE && !commands.isChecked) return
        if(phoneReady() && Workflows.progress()==null) {
            when(Dialogue.clean(raw)) {
                "proactive secretary","open proactive secretary","secretary settings" -> return proactive.menu()
                "review personal alerts","what needs my attention","what needs my attention today" -> return proactive.review()
            }
            if(taskAgent.handle(raw)) return
            if(Dialogue.clean(raw) in setOf("show my preferences","open personal learning","what have you learned")) return learningMenu()
            if(usualContact(raw)) return
            val previous=lastFact
            lastFact=null
            if(Dialogue.cancel(raw)) return cancelDialogue()
            if(Dialogue.repeat(raw) && previous!=null && android.os.SystemClock.elapsedRealtime()-factTime in 0L..60000L)
                return answer(previous)
            Dialogue.missing(raw)?.let { return requestName(it.kind) }
            val route=Dialogue.route(raw)
            if(route!=null && Dialogue.clean(raw)!="whatsapp") return requestName(route.kind)
            if(Dialogue.clean(raw) in setOf("open","open the","launch","open app")) {
                if(askTurn(if(tamil) "எந்த செயலி?" else "Which app should I open?") { response ->
                    val app=Dialogue.clean(response).removePrefix("open ")
                    if(Dialogue.cancel(response) || !app.matches(Regex("""[\p{L}\p{M}0-9 .'-]{2,50}""")) ||
                        Regex("""(?:^| )(?:and|then|call|send|cancel|not|never|don't)(?: |$)""").containsMatchIn(app)) cancelDialogue()
                    else assistant.open(app,emptyList())
                }) return
            }
        }
        if (phoneReady() && Workflows.progress()==null) WhatsAppCalls.parse(raw)?.let {
            actions.run(it,alternatives=alternatives)
            return
        }
        if (phoneReady() && workflows.handle(raw)) return
        if (life.handle(raw)) return
        if (business.handle(raw)) return
        if (goals.handle(raw)) return
        if (secretary.handle(raw)) return
        if (localAI.handle(raw)) return
        val text=if (phoneReady() && prefs.getBoolean("mixed",false)) PrivateRules.mixed(raw) else raw
        if (phoneReady()) {
            val s=NaturalLanguage.normalize(text)
            ConversationRules.network(text)?.let {
                status.text=DeviceControls.apply(this,DeviceAction(it))
                return
            }
            if (ConversationRules.fragment(s)) {
                answer("Please repeat the whole command after the tone.")
                hands.retryOnce()
                return
            }
            if (assistant.communication(s)) return
        }
        if (personal.handle(text)) return
        if (mode == Mode.PHONE) {
            val phrase = NaturalLanguage.normalize(text)
            DeviceRules.parse(text)?.let { status.text=DeviceControls.apply(this,it); return }
            IntentPlanner.localFacts(phrase)?.let { facts(it); return }
            IntentPlanner.ordinal(phrase)?.let { assistant.choose(it); return }
            IntentPlanner.priority(phrase)?.let { assistant.priority(it); return }
            OfficeRules.task(phrase)?.let { mail.handle(it); return }
            if (calls.handle(phrase)) return
            AssistantRules.parse(text)?.let {
                if (it is Request.Launch) assistant.open(it.name,appAlternatives)
                else assistant.run(it)
                return
            }
            MessageRules.route(phrase)?.let { messages.show(it); return }
            if (Commands.parse(phrase) is Command.Hint) {
                DeviceRules.appName(phrase)?.let { assistant.open(it,appAlternatives); return }
            }
            val now = java.util.Date()
            val locale = Locale.forLanguageTag(if (tamil) "ta-IN" else "en-IN")
            val local = when(phrase) {
                "hello","hi","வணக்கம்" -> if (tamil) "வணக்கம்! எப்படி உதவலாம்?" else "Hello! How can I help?"
                "what time is it","what is the time","time","மணி என்ன","இப்போது மணி என்ன" ->
                    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT,locale).format(now)
                "what is today's date","today's date","date","இன்று என்ன தேதி" ->
                    java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL,locale).format(now)
                "battery","battery level","what is my battery percentage","பேட்டரி எவ்வளவு" -> {
                    val percent = getSystemService(android.os.BatteryManager::class.java)
                        .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    if (tamil) "பேட்டரி $percent சதவீதம்" else "Battery is at $percent percent."
                }
                else -> null
            }
            if (local != null) {
                lastFact=local
                factTime=android.os.SystemClock.elapsedRealtime()
                return answer(local)
            }
            val command = Commands.parse(phrase)
            if (command is Command.Hint && command.message.startsWith("Command not recognized") &&
                prefs.getBoolean("intentAI",false) && IntentPlanner.eligible(text)) plan(text)
            else if (command is Command.Hint && command.message.startsWith("Command not recognized")) {
                status.text="I didn’t understand. Please repeat the whole command."
                hands.retryOnce()
            } else actions.run(command,allowDirect = !uncertain && text==raw, alternatives = alternatives)
            return
        }
        runChat(text,chat.payload(model,text,tamil),false)
    }

    private fun runChat(text: String, body: String, personalRequest: Boolean) {
        stopReply()
        val current = ChatRequest()
        val target = mode
        val token = key
        request = current
        status.text = "Thinking… Tap mic to interrupt"
        Thread {
            val result = runCatching { current.send(target,body,token) }
            runOnUiThread {
                if (request !== current || isDestroyed || isFinishing) return@runOnUiThread
                request = null
                status.text = "Tap for a follow-up"
                result.onSuccess {
                    if (personalRequest) {
                        status.text = "Private answer • Ask memory again for another question"
                        privateAnswer(it)
                    } else {
                        chat.remember(text,it)
                        answer(it)
                        if (readQueued) hands.spokenReply()
                    }
                }.onFailure {
                    status.text = "Tap to retry with a new question"
                    answer(when {
                        it is ChatFailure -> it.message.orEmpty()
                        target == Mode.USB -> "Check Ollama, the USB connection and adb reverse on your laptop."
                        else -> "Cloud unavailable. Check internet, model and key."
                    }, false)
                }
            }
        }.start()
    }

    private val prefs by lazy { getPreferences(MODE_PRIVATE) }
    private var tamil = false
    private var engine: SpeechRecognizer? = null
    private var finishingSpeech = false
    private var pendingStart = false
    private lateinit var mic: ImageButton
    private lateinit var status: TextView
    private lateinit var transcript: TextView
    private lateinit var english: Button
    private lateinit var tamilButton: Button
    private lateinit var settings: Button
    private lateinit var clear: Button
    private var dark=false
    private val mint get()=if(dark) "#F6D58C" else "#174E91"
    private val primaryTextHex get()=if(dark) "#FFFFFF" else "#142944"
    private val navigation get()=if(dark) "#10182E" else "#FFFFFF"
    private val ink get()=if(dark) "#090E21" else "#F5F8FC"
    private val muted get()=if(dark) "#AEC3D5" else "#4A617A"
    private val card get()=if(dark) "#19223E" else "#FFFFFF"
    private fun dp(n: Int) = (resources.displayMetrics.density * n).toInt()
    private fun shape(color: String, radius: Int = 24) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(radius).toFloat()
    }
    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }
    private fun label(s: String, size: Int, color: String) = TextView(this).apply {
        text = s
        textSize = size.toFloat()
        setTextColor(Color.parseColor(color))
        gravity = Gravity.CENTER
        setPadding(0,dp(6),0,dp(6))
    }
    private fun action(s: String, click: () -> Unit) = Button(this).apply {
        text = s
        isAllCaps = false
        minHeight = dp(48)
        textSize = 15f
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(if(dark) 0x40EDC987 else 0x28326FB7),
            shape(card,16).apply { setStroke(dp(1),if(dark) 0x40EDC987 else 0xFFC9D9EB.toInt()) },null)
        setTextColor(Color.parseColor(mint))
        setOnClickListener { click() }
    }

    private var showPage: (Int) -> Unit = {}
    private var refreshHome: () -> Unit = {}

    private fun dashboard(shell: LinearLayout, scroll: ScrollView, root: LinearLayout,
                          tools: View, personalTools: View, panel: View, toggles: View, wakeButton: View) {
        val home = column()
        val preferences = column()
        val inbox = column()
        fun move(view: View, target: LinearLayout) {
            root.removeView(view)
            target.addView(view,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(10) })
        }
        preferences.addView(Switch(this).apply {
            text="Dark mode"
            textSize=17f
            minHeight=dp(56)
            setPadding(dp(16),0,dp(16),0)
            background=shape(card,16)
            setTextColor(Color.parseColor(primaryTextHex))
            isChecked=dark
            setOnCheckedChangeListener { _,enabled ->
                if(enabled!=dark) {
                    prefs.edit().putBoolean("darkMode",enabled).apply()
                    returnToSetup=true
                    recreate()
                }
            }
        },-1,-2)
        move(toggles,preferences)
        move(directSwitch,preferences)
        preferences.addView(action("Screen controls • Choose apps") { ScreenControl.configure(this) },-1,-2)
        preferences.addView(label("Enable Screen controls in Accessibility. Say “Hey Success list controls” in a selected app. Say “Hey Success control”, wait for the beep and say “tap Search”.",14,muted),-1,-2)
        preferences.addView(action("Voice check · Calibrate & get packs") { openVoiceLab() },-1,-2)
        preferences.addView(action("Android speech settings") {
            runCatching { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
                .onFailure { status.text="Open speech settings on your phone." }
        },-1,-2)
        preferences.addView(Switch(this).apply {
            text="AI commands • Laptop"
            minHeight=dp(54)
            isChecked=prefs.getBoolean("intentAI",false)
            setOnClickListener {
                stopReply()
                prefs.edit().putBoolean("intentAI",false).apply()
                if (isChecked) {
                    isChecked=false
                    android.app.AlertDialog.Builder(this@MainActivity).setTitle("Use laptop for unfamiliar commands?")
                        .setMessage("In Phone commands, unrecognized voice transcripts and typed requests may go to gemma3:4b on your laptop over USB. They can contain names and private text. Contact lists and message previews are not attached. Review each proposed action. No cloud fallback.")
                        .setNegativeButton("Cancel",null)
                        .setPositiveButton("Enable") { _,_ ->
                            prefs.edit().putBoolean("intentAI",true).apply()
                            isChecked=true
                        }.show()
                }
            }
        },-1,-2)
        preferences.addView(label("Try “Time and battery level” or “Check WhatsApp for urgent messages”.",14,muted))
        move(tools,inbox)
        move(personalTools,inbox)
        while (root.indexOfChild(panel)+1 < root.childCount) {
            val v = root.getChildAt(root.indexOfChild(panel)+1)
            if (v is TextView && v.text=="YOUR TOOLS") root.removeView(v) else move(v,preferences)
        }
        val greeting = label("",24,primaryTextHex).apply {
            gravity=Gravity.START
            setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
        }
        val date = label("",13,muted).apply { gravity=Gravity.START; letterSpacing=.08f }
        home.addView(date,-1,-2)
        home.addView(greeting,-1,-2)
        val metrics = LinearLayout(this)
        val cards = listOf("Messages","Missed","Mail").mapIndexed { i,name ->
            action(name) {
                when(i) { 0 -> messages.show(); 1 -> calls.dashboard(); else -> mail.dashboard() }
            }.apply {
                textSize=14f
                setPadding(dp(2),dp(8),dp(2),dp(8))
                setTextColor(Color.parseColor((if(dark) listOf("#F6D58C","#FFCA9D","#CCC1FF") else listOf("#155D70","#914709","#59368D"))[i]))
                metrics.addView(this,LinearLayout.LayoutParams(0,-2,1f).apply { if (i>0) marginStart=dp(6) })
            }
        }
        val shortcuts = column()
        val favorites = LinearLayout(this)
        shortcuts.addView(favorites,-1,-2)
        shortcuts.addView(metrics,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(10) })
        val catalog = column()
        fun openTool(key: String) {
            if (engine!=null || request!=null || confirming || localAI.busy || confirmation!=null) return
            stopReply()
            rememberChoice("",key)
            when (key) {
                "today" -> personal.planner()
                "flows" -> workflows.menu()
                "memory" -> personal.dashboard()
                "local" -> localAI.menu()
                "desk" -> secretary.open(Desk.HOME)
                "goals" -> goals.dashboard()
                "life" -> life.open()
                "business" -> business.dashboard()
            }
        }
        fun tile(row: LinearLayout, key: String) {
            row.addView(action(HomeProfile.tools.getValue(key)) { openTool(key) }.apply {
                setPadding(dp(6),dp(8),dp(6),dp(8))
                minHeight=dp(62)
            },LinearLayout.LayoutParams(0,-1,1f).apply { setMargins(dp(3),0,dp(3),0) })
        }
        catalog.addView(action("Proactive secretary") {
            if(engine==null && confirmation==null && !localAI.busy) {
                hands.reset()
                stopReply()
                proactive.menu()
            }
        },-1,-2)
        catalog.addView(action("Multi-step assistant") {
            if(engine==null && confirmation==null && !localAI.busy) {
                hands.reset()
                stopReply()
                taskAgent.compose()
            }
        },-1,-2)
        val keys=HomeProfile.tools.keys.toList()
        catalog.addView(label("All tools",22,primaryTextHex))
        keys.chunked(2).forEach { pair ->
            val row=LinearLayout(this)
            pair.forEach { tile(row,it) }
            catalog.addView(row,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8) })
        }
        fun pins()=HomeProfile.pins(prefs.getString("pin0",null),prefs.getString("pin1",null))
        val suggested=action("") {}.apply { visibility=View.GONE }
        shortcuts.addView(suggested,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(6) })
        preferences.addView(Switch(this).apply {
            text="Learn frequent contacts and tools"
            minHeight=dp(54)
            isChecked=prefs.getBoolean("learnChoices",false)
            setOnClickListener {
                if(isChecked) {
                    isChecked=false
                    android.app.AlertDialog.Builder(this@MainActivity).setTitle("Learn from your choices?")
                        .setMessage("Keep up to 60 recent tool selections and confirmed name matches encrypted on this phone. Rank matching contacts, suggest a frequent tool and help offline speech recognize names. No recordings or numbers. Turning this off erases this history.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Enable") { _,_ ->
                            prefs.edit().putBoolean("learnChoices",true).apply()
                            isChecked=true
                        }.show()
                } else {
                    prefs.edit().remove("learnChoices").remove("learnPatterns").apply()
                    learned=null
                    runCatching { choiceStore.saveChoices(null) }.onFailure { status.text="Learning off. Unable to erase history." }
                    refreshHome()
                }
            }
        },-1,-2)
        preferences.addView(action("Personal learning · Review & manage") { learningMenu() },-1,-2)
        fun rebuildPins() {
            favorites.removeAllViews()
            pins().forEach { tile(favorites,it) }
        }
        rebuildPins()
        fun customize() {
            val form=column().apply { setPadding(dp(22),dp(12),dp(22),dp(12)) }
            val name=EditText(this).apply {
                hint="Preferred name (optional)"
                setSingleLine()
                filters=arrayOf(android.text.InputFilter.LengthFilter(24))
                setText(prefs.getString("displayName",""))
            }
            form.addView(name,-1,-2)
            form.addView(label("Choose two different shortcuts",15,muted))
            val selectors=pins().mapIndexed { i,key ->
                Spinner(this).apply {
                    contentDescription="Shortcut ${i+1}"
                    adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,HomeProfile.tools.values.toList())
                    setSelection(keys.indexOf(key))
                    form.addView(this,-1,dp(54))
                }
            }
            val counts=CheckBox(this).apply {
                text="Show inbox counts on Home"
                isChecked=prefs.getBoolean("homeCounts",false)
            }
            form.addView(counts,-1,-2)
            val dialog=android.app.AlertDialog.Builder(this).setTitle("Personalize Home")
                .setView(ScrollView(this).apply { addView(form) })
                .setNegativeButton("Cancel",null).setPositiveButton("Save",null)
                .setNeutralButton("Reset") { _,_ ->
                    prefs.edit().remove("displayName").remove("pin0").remove("pin1").remove("homeCounts").apply()
                    rebuildPins()
                    showPage(0)
                }.show()
            dialog.getButton(-1).setOnClickListener {
                val selected=selectors.map { keys[it.selectedItemPosition] }
                if(selected.distinct().size<2) {
                    Toast.makeText(this,"Choose two different tools",Toast.LENGTH_SHORT).show()
                } else {
                    prefs.edit().putString("displayName",name.text.toString().trim())
                        .putString("pin0",selected[0]).putString("pin1",selected[1])
                        .putBoolean("homeCounts",counts.isChecked).apply()
                    dialog.dismiss()
                    rebuildPins()
                    showPage(0)
                }
            }
        }
        preferences.addView(action("Personalize Home") { customize() },0,LinearLayout.LayoutParams(-1,-2))
        preferences.addView(action("User Guide") { openUserGuide() },0,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
        preferences.addView(action("Offline AI models") { if(engine==null && request==null && !confirming) { stopReply(); localAI.models() } },1,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
        catalog.addView(action("Edit favorites") { customize() },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(20) })
        refreshHome = refresh@{
            val now=java.time.LocalDateTime.now()
            date.text=now.format(java.time.format.DateTimeFormatter.ofPattern("EEEE  ·  d MMMM")).uppercase()
            greeting.text=HomeProfile.greeting(now.hour,tamil,prefs.getString("displayName",null))
            val history=choices()
            val routine=if(extendedLearning()) history?.routine(now,pins()) else null
            val app=if(extendedLearning() && routine==null) history?.frequentApp() else routine?.takeIf { it.kind=="app" }
            val tool=(routine?.takeIf { it.kind=="tool" }?.name ?: history?.tools(pins()))?.takeIf { it in keys }
            val prefix=if(routine!=null) routine.period+" pick · " else "Frequent · "
            suggested.visibility=if(app!=null || tool!=null) View.VISIBLE else View.GONE
            suggested.setOnClickListener(null)
            if(app!=null) {
                suggested.text=prefix+app.name
                suggested.setOnClickListener { openLearnedApp(app) }
            } else if(tool!=null) {
                suggested.text=prefix+HomeProfile.tools.getValue(tool)
                suggested.setOnClickListener { openTool(tool) }
            } else suggested.text=""
            metrics.visibility=if(prefs.getBoolean("homeCounts",false)) View.VISIBLE else View.GONE
            if(metrics.visibility==View.GONE) return@refresh
            val counts=listOf(MessageFeed.rows(InboxView.ALL).count { !it.reviewed },
                runCatching { CallStore(this).rows().count { it.missed } }.getOrDefault(0),MailStore.rows().count { !it.reviewed })
            if (CallListener.connected && counts.none { it>0 }) metrics.visibility=View.GONE
            cards.forEachIndexed { i,b ->
                b.visibility=if (!CallListener.connected || counts[i]>0) View.VISIBLE else View.GONE
                b.text=(if (CallListener.connected) counts[i].toString() else "–")+"\n"+listOf("Messages","Missed","Mail")[i]
            }
        }
        root.addView(home,1,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(12) })
        root.addView(shortcuts,root.indexOfChild(panel),LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(14) })
        root.addView(inbox,-1,-2)
        root.addView(catalog,-1,-2)
        root.addView(preferences,-1,-2)
        inbox.addView(action("Inbox briefing") {
            if (engine==null) {
                stopReply()
                showPage(1)
                assistant.communication("inbox briefing")
            }
        },-1,-2)
        inbox.addView(label("Counts reflect captured notification previews and today’s missed call alerts.",14,muted))
        val nav = LinearLayout(this).apply {
            setBackgroundColor(Color.parseColor(navigation))
            setPadding(dp(4),dp(6),dp(4),dp(6))
        }
        shell.addView(nav,-1,-2)
        val icons=listOf(R.drawable.nav_home,R.drawable.nav_voice,R.drawable.nav_inbox,
            R.drawable.nav_tools,R.drawable.nav_setup)
        val tabs = listOf("Home","Voice","Inbox","Tools","Setup").mapIndexed { index,title ->
            action(title) {
                if (engine!=null || confirmation!=null) return@action
                showPage(index)
            }.apply {
                textSize=12f
                setCompoundDrawablesWithIntrinsicBounds(0,icons[index],0,0)
                compoundDrawablePadding=dp(4)
                setPadding(0,dp(8),0,dp(8))
                nav.addView(this,LinearLayout.LayoutParams(0,-2,1f))
            }
        }
        val voiceViews = (2 until root.indexOfChild(inbox)).map(root::getChildAt)
        showPage = { page ->
            refreshHome()
            catalog.visibility=if(page==3) View.VISIBLE else View.GONE
            home.visibility=if (page==0) View.VISIBLE else View.GONE
            inbox.visibility=if (page==2) View.VISIBLE else View.GONE
            preferences.visibility=if (page==4) View.VISIBLE else View.GONE
            voiceViews.filter { it!==settings }.forEach { v ->
                val visible=when(v) {
                    shortcuts -> page==0
                    stage, status, modeButton, wakeButton -> page<=1 || (page==4 && v===status)
                    else -> page==1
                }
                v.visibility=if(visible) View.VISIBLE else View.GONE
            }
            tabs.forEachIndexed { i,b ->
                b.isSelected=i==page
                b.background=shape(if(i==page) (if(dark) "#3C3227" else "#E2EEFF") else navigation,14).apply {
                    if(i==page && dark) setStroke(dp(1),0x80E8BC70.toInt())
                }
                val tint=Color.parseColor(if (i==page) mint else muted)
                b.setTextColor(tint)
                b.compoundDrawableTintList=android.content.res.ColorStateList.valueOf(tint)
            }
            scroll.scrollTo(0,0)
        }
        showPage(if(returnToSetup) 4 else 0)
        returnToSetup=false
    }

    private var returnToSetup=false
    override fun onSaveInstanceState(outState:Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("themeChange",returnToSetup)
    }
    override fun onCreate(state: Bundle?) {
        returnToSetup=state?.getBoolean("themeChange")==true
        dark=prefs.getBoolean("darkMode",false)
        setTheme(if(dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(state)
        if(android.os.Build.VERSION.SDK_INT>=29) window.decorView.isForceDarkAllowed=false
        window.statusBarColor=Color.parseColor(ink)
        window.navigationBarColor=Color.parseColor(navigation)
        window.decorView.systemUiVisibility=if(dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        tts = android.speech.tts.TextToSpeech(this) { result ->
            runOnUiThread { speechReady = result == android.speech.tts.TextToSpeech.SUCCESS }
        }
        tamil = prefs.getBoolean("tamil", false)
        val scroll = ScrollView(this)
        scroll.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            if(dark) intArrayOf(Color.parseColor("#16284A"),Color.parseColor(ink),Color.parseColor("#101B32")) else intArrayOf(0xFFEBF3FF.toInt(),0xFFFAFCFF.toInt(),0xFFF1F5FA.toInt()))
        val shell = column()
        shell.setBackgroundColor(Color.parseColor(ink))
        shell.setOnApplyWindowInsetsListener { v, i ->
            v.setPadding(0, i.systemWindowInsetTop, 0, i.systemWindowInsetBottom)
            i
        }
        val root = column()
        root.setPadding(dp(18), dp(12), dp(18), dp(16))
        scroll.addView(root)
        shell.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(shell)

        root.addView(LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(ImageView(this@MainActivity).apply { setImageResource(R.drawable.brand) },
                LinearLayout.LayoutParams(dp(50),dp(42)).apply { marginEnd=dp(10) })
            addView(label("MySuccess PA", 19, primaryTextHex).apply {
                gravity = Gravity.START
                setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
            },LinearLayout.LayoutParams(0,-2,1f))
            addView(action("Privacy") { privacy() })
        },-1,-2)
        modeButton = action("Phone commands  ▾") { selectMode() }
        root.addView(modeButton,LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(12) })
        val languages = LinearLayout(this).apply {
            background = shape(card)
            setPadding(dp(4),dp(4),dp(4),dp(4))
        }
        english = action("English") { choose(false) }
        tamilButton = action("தமிழ்") { choose(true) }
        for (b in listOf(english, tamilButton)) languages.addView(b, LinearLayout.LayoutParams(0,-2,1f))
        root.addView(languages, LinearLayout.LayoutParams(-1,-2).apply { setMargins(0,dp(8),0,dp(4)) })
        stage = VoiceStage(this,dark)
        mic = ImageButton(this).apply {
            setImageResource(R.drawable.mic)
            setOnClickListener {
                when {
                    engine==null && confirmation!=null && !confirming -> {
                        // Interrupt the spoken question but retain its answer handler.
                        promptId++
                        stopReply()
                        confirming=true
                        hands.manual()
                    }
                    engine == null -> { dropPrompt(); hands.manual() }
                    finishingSpeech -> finishSession("Cancelled")
                    else -> {
                        waiting()
                        engine?.stopListening()
                    }
                }
            }
        }
        stage.addView(mic, FrameLayout.LayoutParams(dp(94),dp(94),Gravity.CENTER))
        root.addView(stage,-1,dp(150))
        status = label("",17,primaryTextHex).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        status.background=shape(if(dark) "#172640" else "#DFECFF",20)
        status.setPadding(dp(14),dp(10),dp(14),dp(10))
        status.textSize=15f
        root.addView(status,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
        val wakeButton = action("Hands-free  •  Hey Success") { hands.options() }
        hands = HandsFree(this,wakeButton,status,
            { engine!=null || request!=null || localAI.busy }, { tts?.isSpeaking==true },
            { spoken.isChecked && (mode!=Mode.PHONE || commands.isChecked) }, { requestSpeech() },
            { stopReply(); if (engine!=null) finishSession("Hands-free off") })
        val voiceBar=LinearLayout(this).apply {
            addView(wakeButton,LinearLayout.LayoutParams(0,-2,1.6f))
            addView(action("Voice check") { openVoiceLab() },LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(8) })
        }
        root.addView(voiceBar,-1,-2)
        settings = action("Open app settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        settings.visibility = View.GONE
        root.addView(settings,root.indexOfChild(status)+1)
        commands = Switch(this).apply {
            text = "Run voice commands   "
            isChecked = prefs.getBoolean("commands",true)
            minHeight = dp(48)
            setOnCheckedChangeListener { _, enabled ->
                actions.reset()
                prefs.edit().putBoolean("commands",enabled).apply()
                status.text = if (enabled) "Ready for a command" else "Transcription only"
            }
        }
        val toggles = LinearLayout(this).apply { gravity = Gravity.CENTER }
        commands.text = "Commands  "
        spoken = Switch(this).apply {
            text = "  Speak  "
            minHeight = dp(48)
            isChecked = prefs.getBoolean("spoken",true)
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean("spoken",on).apply()
                if (!on) { assistant.cancel(); tts?.stop() }
            }
        }
        toggles.addView(commands)
        toggles.addView(spoken)
        root.addView(toggles)
        directSwitch = Switch(this).apply {
            text = "Direct calls • Default SIM"
            minHeight = dp(50)
            isChecked = prefs.getBoolean("direct",false) && callingAllowed()
            setOnClickListener {
                if (!isChecked) {
                    prefs.edit().putBoolean("direct",false).apply()
                    actions.reset()
                } else {
                    isChecked = false
                    android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Call matching contacts automatically?")
                        .setMessage("A typed or spoken call command with one exact contact and one number starts a call after 3 seconds. Nearby voices can trigger calls. Android uses your default calling SIM or asks you to choose. You can switch this off anytime.")
                        .setNegativeButton("Cancel",null)
                        .setPositiveButton("Enable") { _,_ ->
                            if (callingAllowed()) enableCalling()
                            else requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS,Manifest.permission.CALL_PHONE),91)
                        }.show()
                }
            }
        }
        root.addView(directSwitch,-1,-2)
        root.addView(label("YOUR TOOLS",12,muted).apply {
            letterSpacing = 0.16f
            gravity = Gravity.START
        },-1,-2)
        val tools = LinearLayout(this)
        tools.addView(action("Messages  ↗") {
            if (engine == null) { stopReply(); messages.show() }
        }, LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd = dp(6) })
        tools.addView(action("Calls  ↗") {
            if (engine == null) { stopReply(); calls.dashboard() }
        },LinearLayout.LayoutParams(0,-2,1f))
        root.addView(tools,-1,-2)
        val personalTools = LinearLayout(this)
        personalTools.addView(action("Memory  ↗") {
            if (engine == null) { stopReply(); personal.dashboard() }
        },LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd = dp(6) })
        personalTools.addView(action("Mail & Calendar  ↗") {
            if (engine == null) { stopReply(); mail.dashboard() }
        },LinearLayout.LayoutParams(0,-2,1f))
        root.addView(personalTools,LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(6) })
        val panel = column().apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                if(dark) intArrayOf(0xFF1F3053.toInt(),0xFF121D37.toInt()) else intArrayOf(Color.WHITE,0xFFF9FBFF.toInt())).apply {
                cornerRadius=dp(22).toFloat()
                setStroke(dp(1),0x476A87B9)
            }
            setPadding(dp(16),dp(10),dp(16),dp(12))
        }
        panel.addView(label("CONVERSATION",11,mint).apply {
            letterSpacing=.16f
            gravity=Gravity.START
        },-1,-2)
        transcript = label("",18,primaryTextHex).apply {
            gravity=Gravity.START
            minHeight = dp(36)
            setHintTextColor(Color.parseColor(muted))
        }
        panel.addView(transcript,-1,-2)
        heardButton=action("Review speech") { reviewHeard() }.apply {
            visibility=View.GONE
            textSize=14f
            gravity=Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(12),0,dp(12),0)
        }
        panel.addView(heardButton,-1,-2)
        reply = label("",17,if(dark) "#FCE9BF" else "#183F6E").apply {
            visibility = View.GONE
            gravity=Gravity.START
            background=shape(if(dark) "#263451" else "#E4F0FF",14)
            setPadding(dp(14),dp(12),dp(14),dp(12))
        }
        panel.addView(reply,-1,-2)
        clear = action("Clear") { actions.reset(); clearChat(); status.text = "Tap the mic to speak" }
        panel.addView(LinearLayout(this).apply {
            addView(action("Type / edit") { typeCommand() },LinearLayout.LayoutParams(0,-2,1f))
            addView(clear,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(8) })
        },-1,-2)
        root.addView(panel,root.indexOfChild(voiceBar)+1,LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(14) })
        root.addView(action("Voice navigation  •  Setup") {
            android.app.AlertDialog.Builder(this).setTitle("Control navigation by voice")
                .setMessage("Optional Android accessibility access lets MySuccess PA go Home or reopen the assistant while hands-free is running and your phone is unlocked. It does not read the screen or tap controls. Nearby voices can trigger navigation.\n\nEnable MySuccess PA • Voice navigation, return here and start Hands-free. Say “Hey Success open assistant” or “Hey Success close app” in one phrase. Home leaves the current app running. Disable access in the same settings.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Accessibility settings") { _,_ ->
                    runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        .onFailure { status.text = "Open Accessibility in phone settings." }
                }.show()
        },LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(10) })
        root.addView(action("Voice commands  •  Examples") {
            android.app.AlertDialog.Builder(this)
                .setTitle("Tap the mic, then say")
                .setMessage(listOf(
                    "Open Bluetooth settings  ·  Open Wi-Fi settings",
                    "Inbox briefing  ·  Read emails from Alex  ·  What needs my attention?",
                    "Remind me to reply in 30 minutes  ·  Remember that Mum means Anita",
                    "Media volume 35 percent  ·  Brightness 60 percent",
                    "Pause music  ·  Next song  ·  Navigate to Chennai",
                    "While another app is visible during hands-free, say Hey Success go back, Hey Success recent apps or Hey Success pause music.",
                    "Open Spotify  ·  Open WhatsApp and read unread messages",
                    "Read my latest SMS  ·  Reply saying I will call later",
                    "Send SMS saying I’m on my way  ·  Draft WhatsApp message saying Hello",
                    "Forward this message via WhatsApp  ·  Resend via SMS",
                    "Play Jailer Tamil movie songs on YouTube  ·  Go home",
                    "வாட்ஸ்அப் செய்திகள் படி  ·  யூடியூப் ஜெயிலர் பாடல் போடு",
                    "What time is it?  ·  Battery level", "இன்று என்ன தேதி  ·  மணி என்ன",
                    "For AI chat, tap Phone commands and choose Laptop or Cloud.",
                    "Remember that Alex is my manager  ·  Who is my manager?",
                    "Remind me to send the quote in 15 minutes",
                    "Morning briefing  ·  Evening briefing  ·  Pending tasks",
                    "நினைவுகள்  ·  காலை சுருக்கம்  ·  மாலை சுருக்கம்",
                    "Read emails  ·  Interview invitations  ·  Email summary",
                    "Pending follow-ups  ·  Today’s meetings  ·  Create event",
                    "முக்கிய மின்னஞ்சல்கள்  ·  இன்றைய கூட்டங்கள்",
                    "Read WhatsApp messages  ·  Read SMS",
                    "Important messages  ·  Message summary",
                    "முக்கிய செய்திகள்  ·  செய்தி சுருக்கம்",
                    "Call summary  ·  Missed calls  ·  Call back",
                    "Remind me to call back in 15 minutes",
                    "Busy reply  ·  Answer call  ·  Decline call",
                    "இன்றைய அழைப்புகள்  ·  தவறிய அழைப்புகள்",
                    "Open YouTube  ·  Open WhatsApp", "Open camera  ·  Open contacts",
                    "Volume up  ·  Decrease volume", "Turn on flashlight  ·  Torch off",
                    "Set alarm for 6:30 AM", "Find Ravi  ·  Call Amma",
                    "யூடியூப் திற  ·  கேமரா திற", "சத்தம் கூட்டு  ·  சத்தம் குறை",
                    "டார்ச் ஆன்  ·  டார்ச் ஆஃப்", "காலை 7 மணிக்கு அலாரம் வை",
                    "அம்மா தேடு  ·  அம்மா கால் பண்ணு",
                    "Direct calls start after 3 seconds when enabled. Review alarms in Clock."
                ).joinToString("\n\n"))
                .setPositiveButton("Got it",null).show()
        }, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(12) })
        root.addView(label("Direct calls require one exact contact and one number.",14,muted))
        root.addView(label("Your speech service may process audio online. This app saves no recordings or transcripts.",13,muted))
        choose(tamil)
        dashboard(shell,scroll,root,tools,personalTools,panel,toggles,voiceBar)
    }

    private fun choose(value: Boolean) {
        if (tamil != value) clearChat()
        tamil = value
        refreshHome()
        calls.language(tamil)
        prefs.edit().putBoolean("tamil", value).apply()
        for (b in listOf(english, tamilButton)) {
            val selected = (b === tamilButton) == value
            b.background = shape(if (selected) mint else card)
            b.setTextColor(Color.parseColor(if (selected) ink else muted))
            b.isSelected = selected
        }
        transcript.hint = if (tamil) "யூடியூப் திற" else "Try saying “Open YouTube”"
        if (mode != Mode.PHONE) transcript.hint = if (tamil) "ஒரு கேள்வி கேளுங்கள்" else "Ask a question"
        finishSession(if (tamil) "பேச மைக்கைத் தொடவும்" else "Tap the mic to speak")
    }

    private var hints=emptyList<String>()
    private fun loadHints() {
        if (android.os.Build.VERSION.SDK_INT<33) return
        Thread {
            val names=linkedSetOf<String>()
            runCatching {
                if (checkSelfPermission(Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED) {
                    val people=android.provider.ContactsContract.Contacts.CONTENT_URI
                    contentResolver.query(people,arrayOf("display_name"),"has_phone_number=1",null,"starred DESC, display_name ASC")?.use { cursor ->
                        while (names.size<100 && cursor.moveToNext()) {
                            val name=cursor.getString(0)?.trim() ?: continue
                            if (name.length in 2..55 && name.any(Char::isLetter)) names.add("call $name")
                        }
                    }
                }
            }
            runCatching {
                packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
                    .take(80).forEach { names.add("open "+it.loadLabel(packageManager).toString().take(55)) }
            }
            runOnUiThread { if (!isDestroyed) hints=names.toList() }
        }.start()
    }

    private fun requestSpeech() {
        showPage(1)
        stopReply()
        if (!confirming) reply.visibility = View.GONE
        if (!confirming) { dropPrompt(); actions.reset() }
        settings.visibility = View.GONE
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        else listen()
    }

    private fun callingAllowed() = listOf(Manifest.permission.READ_CONTACTS,Manifest.permission.CALL_PHONE)
        .all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun enableCalling() {
        directSwitch.isChecked = callingAllowed()
        prefs.edit().putBoolean("direct",directSwitch.isChecked).apply()
        status.text = if (directSwitch.isChecked) "Direct calls enabled" else "Allow Phone and Contacts for direct calls"
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, grants: IntArray) {
        super.onRequestPermissionsResult(code,names,grants)
        if (code == 91) { enableCalling(); return }
        if (code == 81) { hands.start(); return }
        if (code == 71) {
            if (grants.firstOrNull() != PackageManager.PERMISSION_GRANTED) status.text = "Notifications off. Review reminders in Memory."
            return
        }
        if (code == 61) {
            if (grants.firstOrNull() == PackageManager.PERMISSION_GRANTED) agenda.open()
            else status.text = "Calendar access denied. You can still create events."
            return
        }
        if (code == 2) {
            actions.permissionResult(grants.firstOrNull() == PackageManager.PERMISSION_GRANTED)
            return
        }
        if (code != 1) return
        if (grants.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            if (hasWindowFocus()) listen() else pendingStart = true
        } else {
            status.text = "Allow microphone access to speak."
            settings.visibility = View.VISIBLE
        }
    }

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        if (focus && pendingStart) { pendingStart = false; listen() }
    }

    private val timeout = Runnable { finishSession("Timed out. Tap to retry.") }
    private fun waiting() {
        finishingSpeech = true
        status.text = "Processing… Tap to cancel"
        mic.contentDescription = "Cancel"
        mic.removeCallbacks(timeout)
        mic.postDelayed(timeout, 12000)
    }

    private fun finishSession(message: String) {
        if (confirming) dropPrompt()
        val old = engine
        engine = null
        if (old != null) hands.finished()
        old?.destroy()
        mic.removeCallbacks(timeout)
        finishingSpeech = false
        stage.volume(0f)
        mic.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.WHITE,Color.parseColor("#F6D58C"),Color.parseColor("#CB9645"))).apply {
            shape = GradientDrawable.OVAL
        }
        mic.contentDescription = "Start listening"
        modeButton.isEnabled = true
        commands.isEnabled = true
        english.isEnabled = true
        tamilButton.isEnabled = true
        clear.isEnabled = transcript.text.isNotEmpty()
        status.text = message
    }

    private fun speechHelp(code:Int,offline:Boolean) {
        if(isFinishing || isDestroyed || !hasWindowFocus()) return
        val lang=if(tamil) "Tamil" else "English"
        val explanation=SpeechLanguages.reason(code,lang,offline)
        android.app.AlertDialog.Builder(this).setTitle("$lang speech")
            .setMessage(explanation+"\n\n"+if(offline)
                "Offline-only is still on. If your phone has no pack, you can turn off Require on-device speech in Privacy. Android may then process audio online."
                else "Check the Android speech service or try an offline pack. You can still use Type / edit.")
            .setPositiveButton("Check packs") { _,_ -> openVoiceLab() }
            .setNeutralButton("Privacy") { _,_ -> privacy() }
            .setNegativeButton("Close",null).show()
    }

    private fun openVoiceLab() {
        if(WakeService.current!=null) Toast.makeText(this,"Stop Hands-free before testing.",Toast.LENGTH_LONG).show()
        else if(engine==null && !localAI.busy) localAI.lab.open()
    }

    private fun listen(attempt:Int=0) {
        if (localAI.busy) { status.text="Wait for local processing"; return }
        val started=android.os.SystemClock.elapsedRealtime()
        if (engine != null) return
        val offline = prefs.getBoolean("offlineSpeech",false)
        val mixed=offline && android.os.Build.VERSION.SDK_INT>=34 && prefs.getBoolean("mixed",false) && phoneReady() && !confirming
        val languages=SpeechLanguages.attempts(tamil,mixed)
        val tag=languages.getOrNull(attempt) ?: return finishSession("Select a language and retry.")
        if (offline && (android.os.Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(this))) {
            hands.reset()
            status.text = "On-device recognition unavailable. Type or change Privacy settings."
            return
        }
        if (!offline && !SpeechRecognizer.isRecognitionAvailable(this)) {
            hands.reset()
            status.text = "Enable a speech recognition service on this phone."
            return
        }
        try {
            val session = if (offline && android.os.Build.VERSION.SDK_INT >= 31)
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            else SpeechRecognizer.createSpeechRecognizer(this)
            engine = session
            modeButton.isEnabled = false
            commands.isEnabled = false
            english.isEnabled = false
            tamilButton.isEnabled = false
            clear.isEnabled = false
            if(!confirming) resetHeard()
            var heardThisTurn=""
            var longest=""
            status.text = "Starting microphone…"
            mic.background = shape("#FFB885",100)
            mic.contentDescription = "Stop listening"
            mic.postDelayed(timeout,30000)
            session.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (engine === session && !finishingSpeech) hands.signalReady()
                    if (engine === session && !finishingSpeech)
                        status.text = if (tamil) "கேட்கிறேன்… நிறுத்தத் தொடவும்" else "Listening… Tap to stop"
                }
                override fun onEndOfSpeech() { if (engine === session) waiting() }
                private fun show(result: Bundle?): Boolean {
                    val line = result?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    if (line.isNotEmpty()) {
                        heardThisTurn=line
                        transcript.text=line
                    }
                    return line.isNotEmpty()
                }
                override fun onPartialResults(result: Bundle?) { if (engine === session && show(result) && heardThisTurn.length>longest.length) longest=heardThisTurn }
                override fun onResults(result: Bundle?) {
                    if (engine !== session) return
                    val decision = if (confirming) confirmation else null
                    val partial=heardThisTurn
                    val finalText = show(result)
                    val lostWhatsApp=(WhatsAppCalls.mentions(partial) || WhatsAppCalls.mentions(longest)) && !WhatsAppCalls.mentions(heardThisTurn) &&
                        (Commands.parse(NaturalLanguage.normalize(heardThisTurn)) as? Command.Person)?.call==true
                    val clipped=lostWhatsApp || VoiceTuning.interrupted(longest,heardThisTurn) ||
                        VoiceTuning.interrupted(partial,heardThisTurn) || ConversationRules.clippedCall(PrivateRules.mixed(partial),PrivateRules.mixed(transcript.text.toString()))
                    localAI.sample(started,finalText && !clipped)
                    if (finalText && decision==null && phoneReady()) {
                        val other=result?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().drop(1).take(7)
                        transcript.text=ConversationRules.recover(transcript.text.toString(),other)
                    }
                    val results=result?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    if(decision==null && phoneReady()) {
                        candidates=VoiceTuning.alternatives(results+listOf(longest))
                        if(candidates.isNotEmpty()) {
                            val score=result?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()
                            val confidence=if(score!=null && score in 0f..1f) "  ·  "+(score*100).toInt()+"%" else ""
                            heardButton.text="Review speech"+confidence+"  ›"
                            heardButton.visibility=View.VISIBLE
                        }
                    }
                    fun person(line:String)=(WhatsAppCalls.parse(line) ?: Commands.parse(NaturalLanguage.normalize(line))) as? Command.Person
                    val main=person(heardThisTurn)
                    val names = results.drop(1).take(7).mapNotNull {
                        person(it)?.takeIf { alt -> alt.call && main?.call==true && main.whatsapp==alt.whatsapp }?.name
                    }
                    finishSession(if (finalText) "Tap to speak again" else "No final result. Try again.")
                    if (decision==null && phoneReady() && (!finalText ||
                        clipped || ConversationRules.clippedCall(partial,transcript.text.toString()))) {
                        status.text=if(candidates.isEmpty()) "Please repeat after the tone." else "I missed part of that. Repeat or tap Review speech."
                        hands.retryOnce()
                        return
                    }
                    if (finalText && hasWindowFocus() && !getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked &&
                        !hands.intercept(transcript.text.toString(),decision==null)) {
                        if (decision==null) hands.commandHeard()
                        if(decision!=null && (clipped || Dialogue.clippedApproval(longest,heardThisTurn))) cancelDialogue()
                        else if (decision != null) decision(transcript.text.toString())
                        else respond(transcript.text.toString(),names,result?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            .orEmpty().drop(1).take(7).mapNotNull { DeviceRules.appName(it) },
                            uncertain=result?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()?.let { it>=0f && it<0.65f }==true)
                    }
                }
                override fun onError(code: Int) {
                    if (engine !== session) return
                    val languageError=code==12 || code==13
                    if(languageError && !confirming && !finishingSpeech && attempt<languages.lastIndex) {
                        // Keep the same privacy mode and wake session. Ignore any stale callbacks.
                        engine=null
                        session.destroy()
                        mic.removeCallbacks(timeout)
                        listen(attempt+1)
                        return
                    }
                    localAI.sample(started,false)
                    val retry=!confirming && code in setOf(3,6,7,8) && mode==Mode.PHONE && commands.isChecked
                    finishSession(when(code) {
                        1,2 -> "Check your internet connection and retry."
                        3,8 -> "Microphone or speech service busy. Try again."
                        6,7 -> "No speech recognized. Tap and try again."
                        9 -> "Check microphone permissions."
                        12,13 -> SpeechLanguages.reason(code,if(tamil) "Tamil" else "English",offline)
                        else -> "Speech service error ($code). Tap to retry."
                    })
                    if(languageError) speechHelp(code,offline)
                    if (retry) hands.retryOnce()
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(value: Float) { if (engine === session) stage.volume(value) }
                override fun onBufferReceived(data: ByteArray?) {}
                override fun onEvent(type: Int, data: Bundle?) {}
            })
            session.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE,tag)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,8)
                if (!confirming && phoneReady()) {
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,1600L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,1100L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,1800L)
                }
                if (!confirming && phoneReady()) SpeechProfile.configure(this,prefs,offline && attempt==0)
                if (attempt==0 && android.os.Build.VERSION.SDK_INT>=33 && offline && mode==Mode.PHONE && commands.isChecked && !confirming) {
                    val phrases=if (checkSelfPermission(Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED)
                        choices()?.frequent().orEmpty().flatMap { listOf("call $it","WhatsApp call $it","WhatsApp video call $it","Open WhatsApp and chat with $it","$it ku call pannu") } + hints
                    else hints.filter { it.startsWith("open ") }
                    putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,ArrayList(listOf("Open Bluetooth settings","Open Wi-Fi settings","Inbox briefing","Read the first one","Ask my files","Ask offline","Plan my day","என் நாள்","வாட்ஸ்அப் ஓபன் பண்ணு")+phrases))
                }
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
            })
        } catch (_: RuntimeException) { hands.reset(); finishSession("Speech service unavailable. Try again.") }
    }

    private val routineCheck=object:Runnable {
        override fun run() {
            personal.checkContext()
            mic.postDelayed(this,300000L)
        }
    }
    override fun onResume() {
        super.onResume()
        mic.postDelayed(routineCheck,1000L)
        if (!callingAllowed()) {
            directSwitch.isChecked = false
            prefs.edit().putBoolean("direct",false).apply()
        }
        if (prefs.getBoolean("expire",false) && SessionPolicy.expired(leftAt,android.os.SystemClock.elapsedRealtime())) endSession()
        leftAt = -1
        hands.attach()
        loadHints()
        refreshHome()
    }

    override fun onNewIntent(next: Intent) {
        super.onNewIntent(next)
        setIntent(next)
    }
    override fun onPostResume() {
        super.onPostResume()
        val data = intent.data ?: return
        if (!MemoryStore(this).accepts(intent)) return
        if (data.scheme != "pa" || data.schemeSpecificPart !in (71..84).map { "memory/$it" }) return
        intent.data = null
        if (getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) return
        stopReply()
        when (data.schemeSpecificPart) {
            "memory/84" -> proactive.review(true)
            "memory/83" -> life.bills()
            "memory/81" -> business.reminders()
            "memory/82" -> business.report(false)
            "memory/80" -> goals.dashboard()
            "memory/71" -> personal.due()
            "memory/72" -> personal.brief(false)
            "memory/73" -> personal.brief(true)
            "memory/74" -> personal.requests()
            "memory/75","memory/78" -> personal.planner()
            "memory/76" -> personal.weekly()
            "memory/77","memory/79" -> personal.brief(false)
        }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code,result,data)
        if (code in listOf(OnPhone.FILE,OnPhone.MODEL) && result==RESULT_OK) {
            data?.data?.takeIf { it.scheme=="content" }?.let { localAI.importFile(code,it) }
        }
        if (code == 51) messages.dictated(if (result == RESULT_OK) data else null)
    }

    override fun onStop() {
        leftAt = android.os.SystemClock.elapsedRealtime()
        editor?.dismiss()
        editor = null
        mail.stop()
        agenda.stop()
        messages.stop()
        actions.reset()
        super.onStop()
    }

    override fun onDestroy() {
        stopReply()
        key = ""
        workflows.destroy()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onPause() {
        lastFact=null
        dropPrompt()
        if (request != null) status.text = "Chat paused"
        stopReply()
        pendingStart = false
        if (engine != null) finishSession("Paused. Tap to speak again.")
        taskAgent.pause()
        workflows.paused()
        goals.stop()
        localAI.lab.close()
        localAI.pauseDownload()
        localAI.clear()
        hands.detach()
        mic.removeCallbacks(routineCheck)
        super.onPause()
    }
}
