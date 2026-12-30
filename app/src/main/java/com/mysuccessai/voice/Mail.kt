package com.mysuccessai.voice

import android.app.*
import android.content.*
import android.net.Uri
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.text.InputType
import android.view.*
import android.widget.*
import org.json.JSONArray
import java.net.*
import java.util.UUID

object MailStore {
    private val items = linkedMapOf<String,Preview>()
    fun prefs(ctx: Context) = ctx.getSharedPreferences("mail",Context.MODE_PRIVATE)
    fun rows() = items.values.sortedByDescending { it.time }
    fun current(p: Preview) = items[p.key] === p
    fun remove(key: String) { items.remove(key) }
    fun clear() = items.clear()
    fun add(p: Preview) {
        if (p.body.isBlank() || OfficeRules.sensitive(p.title+"\n"+p.body)) return
        items[p.key] = p
        if (items.size > 60) rows().lastOrNull()?.let { remove(it.key) }
    }
    fun posted(ctx: Context, sbn: StatusBarNotification) {
        if (sbn.packageName != OfficeRules.GMAIL || !prefs(ctx).getBoolean("enabled",false)) return
        val previous=items.remove(sbn.key)
        val n = sbn.notification
        if (sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || n.category != null && n.category != Notification.CATEGORY_EMAIL && n.category != Notification.CATEGORY_MESSAGE) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val short = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val long = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val body = if (long.contains(short)) long else listOf(short,long).filter { it.isNotBlank() }.joinToString("\n")
        if (title.isBlank()) return
        add(Preview(sbn.key,"Gmail",title.take(150),body.take(3500),sbn.postTime,n.contentIntent,null).apply { inherit(previous) })
    }
    fun tracked(ctx: Context): List<Pair<String,String>> {
        val a = JSONArray(prefs(ctx).getString("tracked","[]") ?: "[]")
        return List(a.length()) { a.getJSONArray(it).let { row -> row.getString(0) to row.getString(1) } }
    }
    fun save(ctx: Context, rows: List<Pair<String,String>>) {
        val a = JSONArray()
        rows.forEach { a.put(JSONArray().put(it.first).put(it.second)) }
        prefs(ctx).edit().putString("tracked",a.toString()).apply()
    }
}

class Mail(private val host: Activity, private val agenda: Agenda, private val messages: Messages,
           private val tamil: () -> Boolean, private val answer: (String) -> Unit) {
    private val prefs = MailStore.prefs(host)
    private var generation = 0
    fun stop() { generation++ }
    private fun toast(text: String) = Toast.makeText(host,text,Toast.LENGTH_LONG).show()
    private fun unlocked() = !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    private fun dialog(title: String) = AlertDialog.Builder(host).setTitle(title).setNegativeButton("Close",null)
    private fun AlertDialog.Builder.display() {
        val d = create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.show()
    }
    private fun menu(title: String, rows: List<String>, pick: (Int)->Unit) {
        dialog(title).setItems(rows.toTypedArray()) { _, i -> if (unlocked()) pick(i) }.display()
    }
    fun dashboard() {
        if (!unlocked()) return
        val enabled = prefs.getBoolean("enabled",false)
        val state = if (!enabled) "Off" else if (CallListener.connected) "On" else "Access needed"
        menu("Mail & calendar",listOf("Gmail previews  •  $state",menuCount("Inbox",MailStore.rows().size),
            "Important mail","Interview invitations","Email briefing",menuCount("Pending follow-ups",MailStore.tracked(host).size),
            "Today's agenda","Create calendar event","Compose in Gmail","Open Gmail","Fetch unread via USB","Clear mail previews")) {
            when(it) {
                0 -> settings()
                1 -> handle(OfficeTask.INBOX)
                2 -> handle(OfficeTask.PRIORITY)
                3 -> handle(OfficeTask.INTERVIEWS)
                4 -> handle(OfficeTask.SUMMARY)
                5 -> handle(OfficeTask.FOLLOWUPS)
                6 -> agenda.open()
                7 -> agenda.create()
                8 -> handle(OfficeTask.COMPOSE)
                9 -> handle(OfficeTask.GMAIL)
                10 -> fetch()
                11 -> { stop(); MailStore.clear(); toast("Mail previews cleared") }
            }
        }
    }
    private fun settings() {
        val d = dialog("Gmail notification previews")
            .setMessage("Read new Gmail alerts in memory. Notification access is shared with Calls and Messages. Older mail requires the optional USB import. Turning previews off clears mail previews but keeps saved follow-up labels.")
            .setPositiveButton("Enable") { _,_ ->
                prefs.edit().putBoolean("enabled",true).apply()
                if (!CallListener.connected) agenda.launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                else toast("Enabled. Wait for a new Gmail notification.")
            }
        if (prefs.getBoolean("enabled",false)) d.setNeutralButton("Disable") { _,_ ->
            prefs.edit().putBoolean("enabled",false).apply()
            stop()
            MailStore.clear()
        }
        d.display()
    }
    private fun followups() {
        val pending = MailStore.tracked(host)
        if (pending.isEmpty()) return toast("Open a mail item and choose Track follow-up.")
        menu("Pending follow-ups",pending.map { it.second }) { index ->
            val record = pending[index]
            menu(record.second,listOf("Mark done","Add calendar reminder","Open Gmail")) {
                when(it) {
                    0 -> { MailStore.save(host,MailStore.tracked(host).filterNot { p -> p.first == record.first }); toast("Completed") }
                    1 -> agenda.create("Follow up: "+record.second)
                    2 -> handle(OfficeTask.GMAIL)
                }
            }
        }
    }
    private fun track(item: Preview) {
        val name = EditText(host).apply { setText(item.title.take(100)); isSaveEnabled = false; hint = "Short label" }
        dialog("Save only this label on your phone").setView(name).setPositiveButton("Track") { _,_ ->
            val label = name.text.toString().trim().take(120)
            if (label.isNotEmpty()) {
                MailStore.save(host,listOf(UUID.randomUUID().toString() to label)+MailStore.tracked(host))
                toast("Added to pending follow-ups")
            }
        }.display()
    }
    fun handle(task: OfficeTask) {
        if (!unlocked()) return
        when(task) {
            OfficeTask.AGENDA -> return agenda.open()
            OfficeTask.CREATE -> return agenda.create()
            OfficeTask.COMPOSE -> return agenda.launch(Intent(Intent.ACTION_SENDTO,Uri.parse("mailto:")).setPackage(OfficeRules.GMAIL))
            OfficeTask.GMAIL -> {
                val intent = host.packageManager.getLaunchIntentForPackage(OfficeRules.GMAIL) ?: return toast("Gmail is unavailable.")
                return agenda.launch(intent)
            }
            OfficeTask.FOLLOWUPS -> return followups()
            else -> Unit
        }
        val all = MailStore.rows()
        if (all.isEmpty() && (!prefs.getBoolean("enabled",false) || !CallListener.connected)) return settings()
        val priority = all.filter { OfficeRules.priority(it.title+" "+it.body) }
        val interviews = all.filter { OfficeRules.interview(it.title+" "+it.body) }
        val rows = when (task) {
            OfficeTask.PRIORITY -> priority
            OfficeTask.INTERVIEWS -> interviews
            else -> all
        }
        if (task == OfficeTask.SUMMARY) {
            val brief = if (tamil()) summaryCounts("மின்னஞ்சல்கள்" to all.size, "முக்கியமானவை" to priority.size,
                "நேர்காணல் தொடர்பானவை" to interviews.size).ifEmpty { "மின்னஞ்சல்கள் இல்லை." }
            else summaryCounts("Mail previews" to all.size, "Important" to priority.size,
                "Interview related" to interviews.size).ifEmpty { "No mail previews." }
            answer(brief)
        }
        if (rows.isEmpty()) return toast("No matching previews. Try a new Gmail alert or USB import.")
        val ordered = if (task == OfficeTask.SUMMARY) priority + (all - priority.toSet()) else rows
        menu(if (task == OfficeTask.SUMMARY) "Briefing • important first" else "Gmail previews", ordered.map {
            (if (it in priority) "★ " else "") + it.title+"\n"+it.body.take(110)
        }) { i ->
            val item = ordered[i]
            messages.compose(item, { track(item) }, { agenda.create(item.body.lineSequence().first().take(120)) })
        }
    }

    fun fetch() {
        val pin = EditText(host).apply {
            hint = "One-time laptop code"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        dialog("USB • Read-only Gmail").setMessage("Run tools/gmail_usb.py on your trusted laptop first. Import up to 20 unread Inbox items. This replaces the last USB batch.").setView(pin)
            .setPositiveButton("Fetch") { _,_ ->
                val code = pin.text.toString()
                if (!code.matches(Regex("[0-9]{10}"))) return@setPositiveButton toast("Enter the 10-digit code.")
                val stamp = ++generation
                toast("Fetching unread email…")
                Thread {
                    val result = runCatching { MailImport.load(code) }
                    host.runOnUiThread {
                        if (generation != stamp || host.isDestroyed || !unlocked()) return@runOnUiThread
                        result.onSuccess { batch ->
                            MailStore.rows().filter { it.key.startsWith("usb:") }.forEach { MailStore.remove(it.key) }
                            batch.forEach { msg -> MailStore.add(Preview("usb:"+msg.id,"Gmail",msg.title,msg.body,msg.time,null,null,msg.address,msg.subject,msg.thread)) }
                            if (batch.isEmpty()) toast("No readable unread mail found.") else handle(OfficeTask.INBOX)
                        }.onFailure { toast("Check USB forwarding, the laptop helper and pairing code.") }
                    }
                }.start()
            }.display()
    }
}
