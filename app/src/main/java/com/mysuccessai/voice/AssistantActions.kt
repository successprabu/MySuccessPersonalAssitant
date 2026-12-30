package com.mysuccessai.voice

import android.app.*
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager

class AssistantActions(private val host: MainActivity, private val messages: Messages,
                       private val speech: () -> TextToSpeech?, private val speak: () -> Boolean,
                       private val follow: () -> Unit, private val show: (String) -> Unit) {
    private var generation = 0
    private var last: java.lang.ref.WeakReference<Preview>? = null
    private fun unlocked() = !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    fun cancel() {
        generation++
        speech()?.setOnUtteranceProgressListener(null)
    }
    private var batchRefs = emptyList<java.lang.ref.WeakReference<Preview>>()
    private var position = -1
    private var expires = 0L
    private fun remember(rows: List<Preview>) {
        batchRefs = rows.map { java.lang.ref.WeakReference(it) }
        position = -1
        last = null
        expires = android.os.SystemClock.elapsedRealtime()+120000
    }
    fun clear() { cancel(); remember(emptyList()) }
    private fun current(p:Preview) = if (p.source=="Gmail") MailStore.current(p)
        else CallListener.connected && MessageFeed.current(p)

    fun communication(s:String):Boolean {
        if (!unlocked()) return true
        val delay=ConversationRules.replyDelay(s)
        if (delay!=null) {
            val p=last?.get()
            if (p==null || !current(p) || android.os.SystemClock.elapsedRealtime()>=expires)
                show("Read the message you want to reply to first.")
            else host.remindReply(p.source+" • "+p.title,delay)
            return true
        }
        if (s in setOf("reply","reply to this","reply to this message","draft a reply") && last!=null) {
            reply("")
            return true
        }
        val named=ConversationRules.named(s)
        val summary=s in setOf("communication summary","inbox briefing","what did i miss","what have i missed","catch me up","communication briefing","செய்தி அறிக்கை")
        val important=s in setOf("what needs a reply","what needs my attention","show priority inbox","priority inbox")
        if (!summary && !important && named==null) return false
        cancel()
        remember(emptyList())
        val messages=if (CallListener.connected) MessageFeed.rows(InboxView.ALL) else emptyList()
        val mail=MailStore.rows()
        val all=(messages+mail).sortedByDescending { it.time }
        if (named!=null) {
            val (type,person)=named
            val list=all.filter {
                val source=when(type) {
                    "whatsapp","whats app" -> it.source.startsWith("WhatsApp")
                    "text","sms" -> it.source=="SMS"
                    "mail","email","emails","gmail" -> it.source=="Gmail"
                    else -> true
                }
                source && ConversationRules.sender(it.title,person) && ("unread" !in s || !it.reviewed)
            }.take(5)
            remember(list)
            if (list.isEmpty()) show("No matching preview. Check notification access or the sender name.")
            else choose(0)
            return true
        }
        val unseen=all.filterNot { it.reviewed }
        val flagged=unseen.filter { it.important || (it.source=="Gmail" && OfficeRules.priority(it.title+" "+it.body)) }
        val list=(if (important) flagged else flagged+(unseen-flagged.toSet())).take(5)
        remember(list)
        val missed=runCatching { CallStore(host).rows().filter { it.missed } }.getOrDefault(emptyList())
        val due=MailStore.tracked(host).size
        val lines=list.mapIndexed { i,p -> "${i+1}. ${p.source} • ${p.title.take(80)}" }
        val info=buildList {
            val counts=summaryCounts("Missed alerts today" to missed.size, "New previews" to unseen.size,
                "Priority matches" to flagged.size, "Tracked email follow-ups" to due)
            if (counts.isNotEmpty()) add("$counts.")
            if (!CallListener.connected) add("Notification access disconnected.")
            if (lines.isNotEmpty()) add("Say read the first one.")
        }.joinToString(" ").ifEmpty { "No new inbox activity." }
        val callers=missed.take(3).joinToString(", ") { it.name }
        show((listOf(info)+lines+listOfNotNull(if (callers.isBlank()) null else "Missed: $callers")).joinToString("\n"))
        narrate(info,emptyList(),Request.Inbox(InboxView.ALL,false,false))
        return true
    }

    fun priority(view: InboxView) {
        if (!unlocked()) return
        cancel()
        remember(emptyList())
        if (!CallListener.connected || !MessageFeed.prefs(host).getBoolean("enabled",false)) return messages.show(view)
        val all = MessageFeed.rows(view).filterNot { it.reviewed }
        val urgent = all.filter { it.important }
        val items = (urgent + all.filterNot { it.important }).take(5)
        remember(items)
        val intro = summaryCounts("New previews" to all.size, "Priority matches" to urgent.size)
            .ifEmpty { "No new previews" } + "."
        val summary = items.mapIndexed { i,p -> "${i+1}. ${p.title}" + if (p.important) " • priority" else "" }
            .joinToString("\n")
        val hint = if (items.isEmpty()) "" else " Say read the first one."
        show("$intro$hint\n$summary")
        narrate("$intro$hint",emptyList(),Request.Inbox(view,false,false))
    }
    fun choose(index: Int) {
        if (!unlocked()) return
        cancel()
        last=null
        val i = IntentPlanner.resolveIndex(index,position,batchRefs.size)
        val item = batchRefs.getOrNull(i)?.get()
        if (android.os.SystemClock.elapsedRealtime()>=expires || item==null || !current(item))
            return show("That preview is missing or expired. Check your messages again.")
        position=i
        read(listOf(item),Request.Inbox(InboxView.ALL,false,false))
    }
    fun reply(text: String) {
        if (!unlocked()) return
        val item = last?.get()
        if (item==null || android.os.SystemClock.elapsedRealtime()>=expires || !current(item))
            return show("Read a current preview before replying.")
        messages.compose(item,initial=text)
    }
    private fun launch(intent: Intent?) = intent != null && runCatching { host.startActivity(intent) }.isSuccess
    private fun openPackage(pkg: String) = launch(host.packageManager.getLaunchIntentForPackage(pkg)).also { if(it) host.rememberApp(pkg) }
    private fun whatsapp() {
        if (!openPackage("com.whatsapp") && !openPackage("com.whatsapp.w4b")) show("WhatsApp unavailable.")
    }
    fun open(name: String, alternatives:List<String> = emptyList()) {
        if (!unlocked()) return
        ConversationRules.network(name)?.let { show(DeviceControls.apply(host,DeviceAction(it))); return }
        if (name == "whatsapp") return whatsapp()
        val pm = host.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher,0).map {
            it.loadLabel(pm).toString().trim() to it.activityInfo.packageName
        }.distinct()
        val primary=DeviceRules.labelKey(name)
        val exact=apps.filter { DeviceRules.labelKey(it.first)==primary }
        val matches=if (exact.isNotEmpty()) exact else {
            val keys=(listOf(name)+alternatives).map(DeviceRules::labelKey)
            apps.filter { DeviceRules.labelKey(it.first) in keys }.ifEmpty {
                ContactMatch.candidates(listOf(name)+alternatives,apps)
            }
        }
        fun launchIndex(index:Int) {
            if (unlocked() && !openPackage(matches[index].second)) show("Could not open that app.")
        }
        if (matches.isEmpty()) return show("No app found. Say the name shown on your home screen.")
        if (exact.size==1) return launchIndex(0)
        if (matches.size<=3 && matches.map { it.first }.distinct().size==matches.size &&
            host.chooseApp(matches.map { it.first },::launchIndex)) return
        AlertDialog.Builder(host).setTitle("Choose an app").setItems(matches.map { it.first+" • "+it.second }.toTypedArray()) { _,i ->
            launchIndex(i)
        }.show()
    }
    private fun youtube(video: Request.Video) {
        val pkg = "com.google.android.youtube"
        if (video.play && launch(Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .setPackage(pkg).putExtra(SearchManager.QUERY,video.query)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS,""))) return
        val uri = Uri.parse("https://www.youtube.com/results").buildUpon()
            .appendQueryParameter("search_query",video.query).build()
        if (!launch(Intent(Intent.ACTION_VIEW,uri).setPackage(pkg)) && !launch(Intent(Intent.ACTION_VIEW,uri)))
            show("YouTube and browser unavailable.")
    }
    private fun share(body: String, sms: Boolean, item: Preview? = null) {
        val target = if (sms) "SMS" else "WhatsApp"
        val dialog = AlertDialog.Builder(host).setTitle("Draft message in $target?")
            .setMessage(body).setNegativeButton("Cancel",null)
            .setPositiveButton("Choose recipient") { _,_ ->
                if (!unlocked() || (item != null && !MessageFeed.current(item))) return@setPositiveButton show("Preview expired.")
                val ok = if (sms) launch(Intent(Intent.ACTION_SENDTO,Uri.parse("smsto:")).putExtra("sms_body",body))
                    else listOf("com.whatsapp","com.whatsapp.w4b").any {
                        launch(Intent(Intent.ACTION_SEND).setPackage(it).setType("text/plain").putExtra(Intent.EXTRA_TEXT,body))
                    }
                if (!ok) show("$target unavailable.")
            }.create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
    }
    fun run(cmd: Request) {
        if (!unlocked()) return
        cancel()
        when(cmd) {
            is Request.Compose -> share(cmd.text,cmd.sms)
            is Request.Video -> youtube(cmd)
            is Request.Launch -> open(cmd.name)
            Request.Home -> if (!launch(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))) show("Home unavailable.")
            else -> {
                if (cmd is Request.Reply && cmd.view==InboxView.ALL) return reply(cmd.text)
                if (!MessageFeed.prefs(host).getBoolean("enabled",false) || !CallListener.connected)
                    return messages.show(InboxView.ALL)
                val view = when(cmd) {
                    is Request.Inbox -> cmd.view
                    is Request.Reply -> cmd.view
                    else -> InboxView.ALL
                }
                val rows = MessageFeed.rows(view)
                if (cmd is Request.Inbox) {
                    val batch = if (cmd.latest) rows.take(1) else rows.filterNot { it.reviewed }.take(5)
                    remember(batch)
                    position=0
                    if (batch.isEmpty()) return show("No matching new previews. Try a fresh WhatsApp or SMS notification.")
                    return read(batch,cmd)
                }
                if (last==null && cmd is Request.Forward) return show("Select a preview to forward first.")
                if (last!=null && android.os.SystemClock.elapsedRealtime()>=expires && cmd is Request.Forward) return show("Read a current message first.")
                val item = if (cmd is Request.Reply && cmd.view != InboxView.ALL) rows.firstOrNull()
                    else if (last != null) last?.get() else rows.firstOrNull()
                if (item == null || !MessageFeed.current(item)) return show("Read a current message first.")
                if (cmd is Request.Reply) messages.compose(item,initial=cmd.text)
                if (cmd is Request.Forward) share(item.body,cmd.sms,item)
            }
        }
    }

    private fun read(batch: List<Preview>, cmd: Request.Inbox) {
        last = java.lang.ref.WeakReference(batch.first())
        val text = batch.joinToString("\n\n") { it.title + ". " + it.body.take(550) +
            if (it.body.length>550) "… Open conversation for the rest." else "" }
        show(text)
        narrate(text,batch,cmd)
    }
    private fun narrate(text: String,batch: List<Preview>,cmd: Request.Inbox) {
        if (!speak()) return
        val engine = speech() ?: return
        val lang = if (text.any { it in '\u0B80'..'\u0BFF' }) "ta" else "en"
        val voice = engine.voices?.firstOrNull { it.locale.language == lang && !it.isNetworkConnectionRequired }
        if (voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS)
            return show("Install an offline $lang voice to hear messages.\n\n$text")
        val turn = generation
        val id = "inbox-$turn"
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(key: String?) {}
            override fun onError(key: String?) {}
            override fun onDone(key: String?) {
                if (key != id) return
                host.runOnUiThread {
                    if (generation != turn) return@runOnUiThread
                    engine.setOnUtteranceProgressListener(null)
                    if (!unlocked() || !host.hasWindowFocus()) return@runOnUiThread
                    batch.filter(::current).forEach { it.reviewed = true }
                    if (cmd.open && cmd.view == InboxView.WHATSAPP) whatsapp()
                    else if (cmd.open && cmd.view == InboxView.SMS)
                        launch(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN,Intent.CATEGORY_APP_MESSAGING))
                }
            }
        })
        if (engine.speak(text,TextToSpeech.QUEUE_FLUSH,null,id) != TextToSpeech.SUCCESS)
            show("Could not start speech.\n\n$text")
        else if (!cmd.open) follow()
    }
}
