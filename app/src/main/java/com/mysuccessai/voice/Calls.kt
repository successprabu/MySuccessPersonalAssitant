package com.mysuccessai.voice

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.widget.Toast
import java.text.DateFormat
import java.util.Date

class Calls(private val host: Activity, private val reply: (String) -> Unit,
            private val search: (String) -> Unit) {
    private val store = CallStore(host)
    private val tamil get() = store.tamil
    private fun msg(en: String, ta: String) = if (tamil) ta else en
    private fun notify(text: String) = Toast.makeText(host,text,Toast.LENGTH_LONG).show()
    private fun launch(intent: Intent) {
        runCatching { host.startActivity(intent) }.onFailure { notify("No compatible app available.") }
    }
    private fun choose(title: String, options: List<String>, pick: (Int) -> Unit) {
        AlertDialog.Builder(host).setTitle(title).setItems(options.toTypedArray()) { _, i -> pick(i) }
            .setNegativeButton("Close",null).show()
    }
    private fun access() {
        AlertDialog.Builder(host).setTitle("Phone notification access")
            .setMessage("Android grants broad notification visibility. MySuccess processes default Phone call alerts and, if enabled separately, WhatsApp and SMS previews. It keeps up to 200 alert names or numbers and times locally, with no cloud sync. Only today's entries appear. Older entries drop on the next call or when you clear history. Enable MySuccess PA in Settings. You can revoke access there.")
            .setPositiveButton("Open settings") { _, _ -> launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            .setNegativeButton("Cancel",null).show()
    }
    fun language(value: Boolean) { store.tamil = value }
    private fun summary(rows: List<CallAlert>): String {
        val missed = rows.count { it.missed }
        val incoming = rows.size - missed
        return msg(
            summaryCounts("Incoming alerts" to incoming,"Missed alerts" to missed)
                .let { if (it.isEmpty()) "No call alerts today." else "Today • $it" },
            summaryCounts("உள்வரும் அழைப்பு அறிவிப்புகள்" to incoming,"தவறிய அழைப்பு அறிவிப்புகள்" to missed)
                .let { if (it.isEmpty()) "இன்று அழைப்புகள் இல்லை." else "இன்று • $it" })
    }
    fun dashboard() {
        val state = if (CallListener.connected) "Connected" else "Enable access"
        val alerts = if (store.announce) "On" else "Off"
        choose("Calls  •  $state\n" + summary(store.rows()),listOf(
            "Phone notification access","Announce callers  •  $alerts","Missed calls","All alerts today",
            "Callback reminder","Busy replies","Open contacts","Add contact","Clear local history"
        )) { index ->
            when(index) {
                0 -> access()
                1 -> if (store.announce) { store.announce = false; dashboard() } else {
                    AlertDialog.Builder(host).setTitle("Announce caller names aloud?")
                        .setMessage("Names may be heard nearby even when locked. Requires Phone notification access, normal ring mode and an offline voice in the selected language.")
                        .setPositiveButton("Enable") { _,_ -> store.announce = true; dashboard() }
                        .setNegativeButton("Cancel",null).show()
                }
                2 -> show(true)
                3 -> show(false)
                4 -> reminder(null,null)
                5 -> busy(null)
                6 -> launch(Intent(Intent.ACTION_VIEW,ContactsContract.Contacts.CONTENT_URI))
                7 -> contact(null)
                8 -> AlertDialog.Builder(host).setMessage("Clear call alerts saved by MySuccess?")
                    .setPositiveButton("Clear") { _,_ -> store.clear(); dashboard() }.setNegativeButton("Cancel",null).show()
            }
        }
    }

    fun handle(phrase: String): Boolean {
        val task = CallRules.task(phrase) ?: return false
        if (host.getSystemService(KeyguardManager::class.java).isDeviceLocked) return true
        val rows = store.rows()
        val last = rows.firstOrNull { it.missed }
        when (task) {
            CallTask.DASHBOARD -> dashboard()
            CallTask.SUMMARY -> if (rows.isEmpty() && !CallListener.connected) access() else reply(summary(rows))
            CallTask.MISSED -> show(true)
            CallTask.BUSY -> busy(null)
            CallTask.CONTACT -> contact(null)
            CallTask.REMIND -> reminder(last,CallRules.minutes(phrase))
            CallTask.CALLBACK -> if (last == null) show(true) else options(last)
            CallTask.ANSWER, CallTask.DECLINE -> {
                if (!CallListener.connected) access()
                else if (!CallListener.perform(task)) notify("No matching ringing Phone button. Use the Phone screen.")
                else notify("Request sent to Phone")
            }
        }
        return true
    }
    private fun label(row: CallAlert) = row.name.ifBlank { "Unknown caller" } + "  •  " +
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(row.time))
    private fun show(missedOnly: Boolean) {
        val rows = store.rows().filter { !missedOnly || it.missed }
        if (rows.isEmpty()) {
            if (!CallListener.connected) access() else reply(msg("No matching alerts observed today.","இன்று அறிவிப்புகள் இல்லை."))
            return
        }
        choose(if (missedOnly) "Missed today" else "Today's Phone alerts",rows.map {
            (if (it.missed) "Missed  ·  " else "Incoming  ·  ") + label(it)
        }) { options(rows[it]) }
    }
    private fun options(row: CallAlert) {
        val number = CallRules.phone(row.name)
        val choices = mutableListOf("Call back","Set a reminder","Draft a busy reply","Save contact")
        choose(label(row),choices) {
            when(it) {
                0 -> when {
                    number != null -> launch(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",number,null)))
                    row.name.isNotEmpty() -> search(row.name)
                    else -> launch(Intent(Intent.ACTION_DIAL))
                }
                1 -> reminder(row,null)
                2 -> busy(number)
                3 -> contact(number)
            }
        }
    }
    private fun contact(number: String?) {
        val intent = Intent(Intent.ACTION_INSERT,ContactsContract.Contacts.CONTENT_URI)
        if (number != null) intent.putExtra(ContactsContract.Intents.Insert.PHONE,number)
        launch(intent)
    }
    private fun reminder(row: CallAlert?, minutes: Int?) {
        val title = "Call back " + row?.name.orEmpty()
        val choices = if (minutes == null) listOf(5,15,30,60) else listOf(minutes)
        choose("$title • Clock timer",choices.map { "Open Clock for $it min" }) {
            launch(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH,choices[it]*60)
                .putExtra(AlarmClock.EXTRA_MESSAGE,title).putExtra(AlarmClock.EXTRA_SKIP_UI,false))
        }
    }
    private fun busy(number: String?) {
        val templates = if (tamil) listOf("நான் கூட்டத்தில் இருக்கிறேன். பிறகு அழைக்கிறேன்.","இப்போது பேச முடியவில்லை. தயவுசெய்து செய்தி அனுப்பவும்.")
            else listOf("I'm in a meeting. I'll call you back.","I can't speak right now. Please text me if it's urgent.")
        choose("Choose an SMS draft • review recipient",templates) {
            launch(Intent(Intent.ACTION_SENDTO,Uri.parse("smsto:"+number.orEmpty())).putExtra("sms_body",templates[it]))
        }
    }
}
