package com.mysuccessai.voice

import android.app.*
import android.content.Intent
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.*
import android.widget.*
import java.text.DateFormat
import java.util.Date

class Messages(private val host: Activity, private val tamil: () -> Boolean,
               private val announceSummary: (String) -> Unit,
               private val speech: () -> TextToSpeech?, private val mode: () -> Mode,
               private val model: () -> String, private val key: () -> String) {
    private val prefs = MessageFeed.prefs(host)
    private var dictation: EditText? = null
    private var active: ChatRequest? = null
    private fun toast(text: String) = Toast.makeText(host,text,Toast.LENGTH_LONG).show()
    private fun unlocked() = !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    private fun dialog(title: String) = AlertDialog.Builder(host).setTitle(title).setNegativeButton("Close",null)
    private fun AlertDialog.Builder.display(): AlertDialog {
        val d = create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.show()
        return d
    }
    private fun choose(title: String, options: List<String>, pick: (Int) -> Unit) {
        dialog(title).setItems(options.toTypedArray()) { _,i -> pick(i) }.display()
    }
    private fun access() {
        dialog("Notification access").setMessage("Android grants broad access to notifications. MySuccess PA uses the default Phone app for call tracking and, with message previews enabled, WhatsApp and the default SMS app. Choose MySuccess PA in settings and return here.")
            .setPositiveButton("Settings") { _,_ -> host.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }.display()
    }
    fun show(view: InboxView? = null) {
        if (!unlocked()) return
        if (!prefs.getBoolean("enabled",false)) {
            dialog("Enable message previews?").setMessage("Keep up to 80 new WhatsApp, WhatsApp Business and SMS notification previews in memory. Android notification access is shared with Calls. No message is sent to AI without a separate request. Turn this off in Messages to clear previews.")
                .setPositiveButton("Enable") { _,_ ->
                    prefs.edit().putBoolean("enabled",true).apply()
                    if (CallListener.connected) show(view) else access()
                }.display()
            return
        }
        val all = MessageFeed.rows(InboxView.ALL)
        val unread = all.filterNot { it.reviewed }
        val sms = unread.count { it.source == "SMS" }
        val wa = unread.size - sms
        val urgent = unread.count { it.important }
        val summary = if (tamil()) summaryCounts("வாட்ஸ்அப்" to wa, "குறுஞ்செய்தி" to sms,
            "முக்கிய செய்திகள்" to urgent).ifEmpty { "புதிய செய்திகள் இல்லை." }
        else summaryCounts("New WhatsApp previews" to wa, "New SMS previews" to sms,
            "Important" to urgent).ifEmpty { "No new message previews." }
        if (view != null && !CallListener.connected) return access()
        if (view == InboxView.SUMMARY) return announceSummary(summary)
        if (view != null) {
            val rows = MessageFeed.rows(view)
            if (rows.isEmpty()) {
                dialog("No previews yet").setMessage("Try a new incoming message with notification previews enabled. Hidden, grouped or sensitive alerts may be skipped.").display()
                return
            }
            choose("Messages  •  ${rows.size}",rows.map {
                val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it.time))
                (if (it.reviewed) "" else "● ") + (if (it.important) "★ " else "") + it.title + "\n" + it.source + "   " + time
            }) { compose(rows[it]) }
            return
        }
        val on = prefs.getBoolean("announce",false)
        val connection = if (CallListener.connected) "Connected" else "Access needed"
        choose("Messages  •  $connection\n$summary",listOf("All previews","WhatsApp","SMS","★ Important",
            "Read summary","Announce new messages  •  " + if (on) "On" else "Off",
            "Notification access","Clear previews","Disable & clear previews","WhatsApp auto-reply")) { i ->
            when(i) {
                in 0..4 -> show(InboxView.values()[i])
                5 -> { prefs.edit().putBoolean("announce",!on).apply(); show() }
                6 -> access()
                7 -> { MessageFeed.clear(); show() }
                9 -> replySettings()
                8 -> { prefs.edit().clear().apply(); MessageFeed.clear(); toast("Message previews disabled") }
            }
        }
    }
    private fun replySettings() {
        if(!unlocked()) return
        if(!CallListener.connected) return access()
        val rules=MessageFeed.away.active()
        val list=MessageFeed.rows(InboxView.WHATSAPP).filter { it.chatKey!=null && it.reply!=null }
            .distinctBy { it.chatKey }
        val entries=rules.map { "Turn off · "+it.chat.title+if(it.ai) " · AI\n"+it.profile.summary() else " · Fixed" }+
            list.map { "Set reply · "+it.chatKey!!.title+"\n"+it.source+" • "+it.body.take(42) }
        if(entries.isEmpty()) {
            dialog("WhatsApp auto-reply").setMessage("Wait for a new message from the person or group. Keep its notification. WhatsApp must provide a conversation ID and Reply action.").display()
            return
        }
        choose("WhatsApp · allowed chats",entries) { i ->
            if(!unlocked()) return@choose
            if(i<rules.size) {
                MessageFeed.away.remove(rules[i].chat)
                toast("Auto-reply off")
                return@choose
            }
            val item=list[i-rules.size]
            if(!valid(item)) return@choose
            val chat=item.chatKey!!
            choose(chat.title,listOf("Fixed reply","AI contextual reply · on this phone")) { mode ->
                if(valid(item)) {
                    if(mode==1) configureAI(item,chat) else fixedReply(item,chat)
                }
            }
        }
    }
    private fun configureAI(item:Preview,chat:ChatKey) {
        val prior=MessageFeed.away.current(chat)?.profile ?: ReplyProfile()
        val box=LinearLayout(host).apply {
            orientation=LinearLayout.VERTICAL
            val pad=(20*resources.displayMetrics.density).toInt()
            setPadding(pad,pad/2,pad,pad/2)
        }
        fun selector(title:String,values:List<String>,selected:Int):Spinner {
            box.addView(TextView(host).apply { text=title })
            return Spinner(host).apply {
                adapter=ArrayAdapter(host,android.R.layout.simple_spinner_dropdown_item,values)
                setSelection(selected)
                minimumHeight=(52*resources.displayMetrics.density).toInt()
                box.addView(this)
            }
        }
        val tone=selector("Tone",Tone.entries.map { it.label },prior.tone.ordinal)
        val lang=selector("Language",ReplyLanguage.entries.map { it.label },prior.language.ordinal)
        val context=CheckBox(host).apply {
            text="Use recent messages in this chat"
            isChecked=prior.memory
        }
        box.addView(context)
        box.addView(TextView(host).apply {
            text="Up to 12 eligible previews and assistant replies from the last 30 minutes, in memory only. Group members share this context. Switching off or replacing the rule clears it."
        })
        dialog(chat.title).setView(ScrollView(host).apply { addView(box) })
            .setNegativeButton("Cancel",null).setPositiveButton("Preview") { _,_ ->
                if(valid(item)) previewAI(item,chat,ReplyProfile(Tone.entries[tone.selectedItemPosition],
                    ReplyLanguage.entries[lang.selectedItemPosition],context.isChecked))
            }.display()
    }
    private fun previewAI(item:Preview,chat:ChatKey,profile:ReplyProfile) {
        if(!OnPhone.hasModel(host)) return toast("Install a local model under On this phone first.")
        if(!ContextReply.eligible(item.body)) return toast("Choose a short, non-sensitive message to preview.")
        fun ready()= !host.isDestroyed && !host.isFinishing && unlocked() && MessageFeed.current(item) &&
            prefs.getBoolean("enabled",false) && CallListener.connected
        toast("Preparing a sample on this phone. Nothing will be sent.")
        OnPhone.suggest(host,item.body,::ready,profile,emptyList()) { sample ->
            if(!ready()) return@suggest
            if(sample==null) return@suggest toast("No suitable AI reply. Try a simple greeting or check the local model.")
            dialog("Allow AI replies to "+chat.title+"?").setMessage(
                profile.summary()+"\n"+item.source+" · "+item.body.take(120)+"\n\nSample only — [Auto] "+sample+
                "\n\nNew messages in this chat may receive different AI replies without review while unlocked. AI can make mistakes. Everyone in a group can see replies. Sensitive or unsupported messages may be skipped. Up to six per 30 seconds. Turn off in WhatsApp auto-reply.").setNegativeButton("Cancel",null)
                .setPositiveButton("Allow AI for this chat") { _,_ ->
                    if(ready()) {
                        val ok=MessageFeed.away.arm(AwayReplies.Rule(chat,"AI",System.currentTimeMillis(),ai=true,profile=profile))
                        toast(if(ok) "AI replies enabled for this chat" else "Could not enable AI replies.")
                    }
                }.display()
        }
    }
    private fun fixedReply(item:Preview,chat:ChatKey) {
            val input=EditText(host).apply {
                hint="Exact automatic reply"
                isSaveEnabled=false
                importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
                imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                filters=arrayOf(android.text.InputFilter.LengthFilter(500))
            }
            dialog(chat.title).setView(input).setPositiveButton("Review") { _,_ ->
                val body=input.text.toString().trim()
                if(!valid(item)) return@setPositiveButton
                if(body.isBlank() || MessageRules.sensitive(body)) {
                    toast("Enter a reply without sensitive information.")
                    return@setPositiveButton
                }
                dialog("Enable automatic reply?").setMessage("${item.source} · ${chat.title}\n\n$body\n\nSend this automatically for each new eligible message in this chat while unlocked until turned off. Rapid exchanges are limited to six replies in 30 seconds. In a group everyone can see it. Clearing previews or stopping the app cancels this rule.")
                    .setPositiveButton("Allow this chat") { _,_ ->
                        if(valid(item) && prefs.getBoolean("enabled",false) && CallListener.connected) {
                            val ok=MessageFeed.away.arm(AwayReplies.Rule(chat,body,System.currentTimeMillis()))
                            toast(if(ok) "Auto-reply enabled for this chat" else "Could not enable. Maximum 12 chats.")
                        }
                    }.display()
            }.display()
    }

    private fun valid(item: Preview): Boolean {
        if (unlocked() && (if (item.source == "Gmail") MailStore.current(item) else MessageFeed.current(item))) return true
        toast("Preview changed or expired. Reopen Messages.")
        return false
    }
    private fun read(item: Preview, content: String = item.body) {
        if (!valid(item)) return
        val engine = speech() ?: return toast("Speech unavailable")
        val lang = if (content.any { it in '\u0B80'..'\u0BFF' }) "ta" else "en"
        val offline = engine.voices?.firstOrNull { it.locale.language == lang && !it.isNetworkConnectionRequired }
        if (offline == null || engine.setVoice(offline) != TextToSpeech.SUCCESS) return toast("Install an offline $lang voice first.")
        engine.speak(content.take(3500),TextToSpeech.QUEUE_FLUSH,null,"preview")
    }
    fun compose(item: Preview, track: (() -> Unit)? = null, event: (() -> Unit)? = null, initial: String = "") {
        val mail = item.source == "Gmail"
        if (!valid(item)) return
        item.reviewed = true
        val pad = (18 * host.resources.displayMetrics.density).toInt()
        val box = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL; setPadding(pad,0,pad,pad) }
        val draft = EditText(host).apply {
            hint = "Type a reply or dictate below"
            setText(initial)
            minLines = 2
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val note = TextView(host).apply { textSize = 15f }
        fun button(label: String, tap: () -> Unit) {
            box.addView(Button(host).apply { text = label; isAllCaps = false; setOnClickListener { tap() } },-1,-2)
        }
        val window = dialog(item.source + "  •  " + item.title).setView(ScrollView(host).apply { addView(box) }).create()
        window.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        box.addView(TextView(host).apply { text = item.body; textSize = 18f })
        button("Read aloud") { read(item) }
        box.addView(note)
        if (mail) button("Read AI result aloud") {
            val content = note.text.toString().substringAfter("\n","").ifBlank { draft.text.toString() }
            if (content.isBlank()) toast("Generate a summary or reply first.") else read(item,content)
        }
        box.addView(draft,-1,-2)
        button("Dictate reply") {
            if (!valid(item)) return@button
            speech()?.stop()
            dictation = draft
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,if (tamil()) "ta-IN" else "en-IN")
            runCatching { host.startActivityForResult(intent,51) }.onFailure {
                dictation = null
                toast("Use the microphone on your keyboard instead.")
            }
        }
        if (track != null) button("Track follow-up") { if (valid(item)) track() }
        if (event != null) button("Create calendar event") { if (valid(item)) event() }
        button(if (mail) "AI summary, reply or translation" else "AI reply or English translation") {
            if (!valid(item)) return@button
            if (mode() == Mode.PHONE) {
                note.text = "Select Laptop or Ollama Cloud on the home screen, then reopen the item."
                return@button
            }
            val tasks = if (mail) listOf(WritingTask.SUMMARY,WritingTask.PROFESSIONAL,WritingTask.TRANSLATE,WritingTask.POLISH)
                else listOf(WritingTask.REPLY,WritingTask.TRANSLATE,WritingTask.POLISH)
            choose(mode().title,tasks.map { it.label }) { index ->
                val task = tasks[index]
                val input = if (task == WritingTask.POLISH) draft.text.toString() else item.body
                if (input.isBlank() || (if (mail) OfficeRules.sensitive(input) else MessageRules.sensitive(input))) {
                    note.text = "Add text first. Sensitive text is excluded."
                } else {
                    dialog("Send this text to ${mode().title}?").setMessage(input)
                        .setPositiveButton("Continue") { _,_ ->
                            if (valid(item)) generate(task,input,item,note,draft)
                        }.display()
                }
            }
        }
        if (mail) {
            button("Open draft in Gmail") {
                if (!valid(item)) return@button
                val intent = Intent(Intent.ACTION_SENDTO,android.net.Uri.parse("mailto:"+android.net.Uri.encode(item.address)))
                    .setPackage(OfficeRules.GMAIL).putExtra(Intent.EXTRA_TEXT,draft.text.toString())
                if (item.subject.isNotBlank()) intent.putExtra(Intent.EXTRA_SUBJECT,"Re: "+item.subject)
                dialog("Review in Gmail").setMessage("New draft. Check the address before sending.\n"+item.address.ifBlank { "Add the recipient in Gmail." })
                    .setPositiveButton("Continue") { _,_ ->
                        runCatching { host.startActivity(intent) }.onFailure { toast("Gmail unavailable. Copy the draft manually.") }
                    }.display()
            }
        } else if (item.reply != null) {
            button("Review reply") {
                val text = draft.text.toString().trim()
                if (text.isEmpty()) { draft.error = "Enter a reply"; return@button }
                if (!valid(item)) return@button
                dialog("Reply via ${item.source} to ${item.title}?").setMessage(text)
                    .setPositiveButton("Send") { _,_ ->
                        if (MessageFeed.send(host,item,text)) {
                            toast("Reply handed to ${item.source}. Check the conversation for delivery.")
                            window.dismiss()
                        } else toast("Reply unavailable. Check the original conversation.")
                    }.display()
            }
        } else note.text = "No quick reply available. Select and copy the draft, then open the conversation."
        if (item.open != null) button("Open in ${item.source}") {
            if (valid(item)) runCatching { item.open.send(); window.dismiss() }.onFailure { toast("Notification expired") }
        }
        window.setOnDismissListener { stop(); dictation = null; speech()?.stop() }
        window.show()
    }

    fun dictated(data: Intent?) {
        val field = dictation
        dictation = null
        val words = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (unlocked() && field?.isAttachedToWindow == true && !words.isNullOrBlank()) {
            if (field.text.isNotEmpty()) field.append(" ")
            field.append(words)
        }
    }
    fun stop() {
        active?.cancel()
        active = null
    }
    private fun generate(task: WritingTask, text: String, item: Preview, note: TextView, draft: EditText) {
        stop()
        val client = ChatRequest()
        active = client
        val target = mode()
        val token = key()
        val payload = MessageRules.payload(model(),task,text,tamil(),item.source == "Gmail")
        val before = draft.text.toString()
        note.text = "Working…"
        Thread {
            val result = runCatching { client.send(target,payload,token) }
            host.runOnUiThread {
                if (active !== client || !note.isAttachedToWindow || !valid(item)) return@runOnUiThread
                active = null
                result.onSuccess {
                    if (task == WritingTask.SUMMARY || task == WritingTask.TRANSLATE || before != draft.text.toString() ||
                        (task != WritingTask.POLISH && before.isNotBlank())) {
                        note.text = task.label + "\n" + it
                        note.setTextIsSelectable(true)
                    } else {
                        draft.setText(it)
                        note.text = "Review and edit the suggestion before sending."
                    }
                }.onFailure { note.text = "Check the selected Ollama model and connection." }
            }
        }.start()
    }
}
