package com.mysuccessai.voice

import android.Manifest.permission.*
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.*
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.MediaStore
import java.util.Locale

class PhoneActions(private val host: MainActivity, private val report: (String) -> Unit) {
    private var pending: Command? = null
    private var generation = 0
    private var picker: AlertDialog? = null

    fun reset() {
        generation++
        pending = null
        picker?.dismiss()
        picker = null
    }

    fun permissionResult(granted: Boolean) {
        val command = pending ?: return
        pending = null
        if (granted) run(command) else report("Permission denied. Enable it in app settings to use this command.")
    }

    fun run(cmd: Command, allowDirect: Boolean = false, alternatives: List<String> = emptyList()) {
        val direct = allowDirect && host.getPreferences(Activity.MODE_PRIVATE).getBoolean("direct",false)
        reset()
        if (host.getSystemService(KeyguardManager::class.java).isDeviceLocked) {
            report("Unlock the phone and try again.")
            return
        }
        val permission = when (cmd) {
            is Command.Torch, Command.Open(Command.Target.CAMERA) -> CAMERA
            is Command.Person -> if (number(cmd) == null) READ_CONTACTS else null
            else -> null
        }
        if (permission != null && host.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            pending = cmd
            host.requestPermissions(arrayOf(permission), 2)
            return
        }
        try {
            when (cmd) {
                is Command.Hint -> report(cmd.message)
                is Command.Open -> open(cmd.target)
                is Command.Volume -> {
                    val audio = host.getSystemService(AudioManager::class.java)
                    if (audio.isVolumeFixed) return report("This phone has fixed volume.")
                    val direction = if (cmd.up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
                    report("Media volume " + if (cmd.up) "up" else "down")
                }
                is Command.Torch -> {
                    val manager = host.getSystemService(CameraManager::class.java)
                    val id = manager.cameraIdList.firstOrNull {
                        val c = manager.getCameraCharacteristics(it)
                        c[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true &&
                            c[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK
                    } ?: return report("No rear flashlight found.")
                    manager.setTorchMode(id, cmd.on)
                    report(if (cmd.on) "Flashlight on" else "Flashlight off")
                }
                is Command.Alarm -> launch(Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, cmd.hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, cmd.minute)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, false),
                    "Check Clock for %02d:%02d".format(Locale.ROOT, cmd.hour, cmd.minute))
                is Command.Person -> number(cmd)?.let { dial(it) } ?: search(cmd,direct,alternatives)
            }
        } catch (_: CameraAccessException) {
            report("Flashlight unavailable. Close the camera and retry.")
        } catch (_: RuntimeException) {
            report("Action unavailable. Check permissions and device settings.")
        }
    }

    private fun open(target: Command.Target) {
        val pm = host.packageManager
        val intent = when (target) {
            Command.Target.YOUTUBE -> pm.getLaunchIntentForPackage("com.google.android.youtube")
            Command.Target.WHATSAPP -> pm.getLaunchIntentForPackage("com.whatsapp")
                ?: pm.getLaunchIntentForPackage("com.whatsapp.w4b")
            Command.Target.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            Command.Target.CONTACTS -> Intent(Intent.ACTION_VIEW, android.provider.ContactsContract.Contacts.CONTENT_URI)
        }
        if (intent == null) report("App not installed or disabled.")
        else launch(intent, "Opened " + target.name.lowercase(Locale.ROOT),true)
    }

    private fun launch(intent: Intent, message: String,remember:Boolean=false) {
        try {
            host.startActivity(intent)
            if(remember) intent.component?.packageName?.let { host.rememberApp(it) }
            report(message)
        } catch (_: ActivityNotFoundException) {
            report("No compatible app installed.")
        } catch (_: SecurityException) {
            report("This action is blocked by the phone.")
        }
    }

    private fun number(cmd: Command.Person) = cmd.name.replace(Regex("[ -]"), "")
        .takeIf { cmd.whatsapp==null && cmd.call && it.matches(Regex("[+]?\\d{3,15}")) }

    private fun dial(n: String) {
        if (!n.matches(Regex("[+0-9() .-]+"))) return report("Open Contacts to review this number.")
        launch(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel",n,null)), "Review the number in Phone before calling.")
    }

    private fun countdown(name: String, n: String, token: Int,learnExact:Boolean=false) {
        if (host.checkSelfPermission(CALL_PHONE) != PackageManager.PERMISSION_GRANTED) return dial(n)
        val dialog = AlertDialog.Builder(host)
            .setTitle("Calling $name")
            .setMessage("$n\nDefault calling SIM • Starting in 3 seconds")
            .setNegativeButton("Cancel") { _,_ -> report("Call cancelled") }
            .create()
        dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        picker = dialog
        dialog.show()
        val view = dialog.window?.decorView ?: return
        view.postDelayed({
            if (token != generation || !dialog.isShowing || !view.hasWindowFocus() ||
                host.isFinishing || host.isDestroyed || host.getSystemService(KeyguardManager::class.java).isDeviceLocked) {
                dialog.dismiss()
                return@postDelayed
            }
            dialog.dismiss()
            if (host.checkSelfPermission(CALL_PHONE) != PackageManager.PERMISSION_GRANTED ||
                !host.getPreferences(Activity.MODE_PRIVATE).getBoolean("direct",false)) return@postDelayed dial(n)
            // Leave account selection to Android and the user's calling SIM preference.
            runCatching { host.startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel",n,null))) }
                .onFailure { dial(n) }
                .onSuccess { if(learnExact) host.rememberChoice(name,name) }
        },3000)
    }

    private fun reviewWhatsApp(heard:String,kind:Command.WhatsApp, matches:List<Pair<String,String>>,token:Int) {
        val rows=matches.distinctBy { it.first to android.telephony.PhoneNumberUtils.normalizeNumber(it.second) }
        fun choose(i:Int) {
            if(token!=generation || host.isDestroyed || host.isFinishing ||
                host.getSystemService(KeyguardManager::class.java).isDeviceLocked) return
            val (name,n)=rows[i]
            host.rememberChoice(heard,name,kind.label)
            if (!heard.equals(name,true)) host.nameCorrection(heard,name)
            whatsapp(kind,name,n,token)
        }
        if(rows.size<=3 && host.askWhatsApp(kind,rows,::choose)) return
        picker=AlertDialog.Builder(host).setTitle(kind.label+" · confirm contact")
            .setItems(rows.map { it.first+"\n"+it.second }.toTypedArray()) { _,i -> choose(i) }
            .setNegativeButton("Cancel",null).create().also {
                it.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                it.show()
            }
    }

    // Use only the WhatsApp contact action for the confirmed number. Never fall back to the SIM.
    private fun whatsapp(kind:Command.WhatsApp,name:String,number:String,token:Int) {
        val region=runCatching { host.getSystemService(android.telephony.TelephonyManager::class.java)
            .simCountryIso.uppercase(Locale.ROOT) }.getOrNull().orEmpty()
        val clean=android.telephony.PhoneNumberUtils.normalizeNumber(number)
        val international=if(clean.startsWith("+")) clean else
            android.telephony.PhoneNumberUtils.formatNumberToE164(clean,region)
        val digits=international?.removePrefix("+")?.takeIf { it.matches(Regex("[1-9][0-9]{6,14}")) }
            ?: return report("Save $name with a country code, then try again.")
        if(kind==Command.WhatsApp.CHAT) {
            for(pkg in listOf("com.whatsapp","com.whatsapp.w4b")) {
                val chat=Intent(Intent.ACTION_VIEW,Uri.parse("https://wa.me/$digits")).setPackage(pkg)
                if(runCatching { host.startActivity(chat) }.isSuccess) {
                    val ready=WakeService.current?.prepareDraft(pkg,name)==true
                    val hint=if(ready) "Wait for the tone, then dictate. Say Cancel to stop."
                        else "Use the keyboard mic. For automatic dictation enable Hands-free and allow WhatsApp in Screen controls."
                    android.widget.Toast.makeText(host,hint,android.widget.Toast.LENGTH_LONG).show()
                    return
                }
            }
            return report("Could not open WhatsApp.")
        }
        Thread {
            val row=runCatching {
                host.contentResolver.query(Data.CONTENT_URI,arrayOf(Data._ID),
                    "${Data.MIMETYPE}=? AND ${Data.DATA1}=?",arrayOf(kind.mime,"$digits@s.whatsapp.net"),null)
                    ?.use { if(it.count==1 && it.moveToFirst()) it.getLong(0) else null }
            }.getOrNull()
            host.runOnUiThread {
                if(token!=generation || host.isDestroyed || host.isFinishing ||
                    host.getSystemService(KeyguardManager::class.java).isDeviceLocked) return@runOnUiThread
                if(row!=null) {
                    val uri=android.content.ContentUris.withAppendedId(Data.CONTENT_URI,row)
                    val call=Intent(Intent.ACTION_VIEW).setDataAndType(uri,kind.mime).setPackage("com.whatsapp")
                    if(runCatching { host.startActivity(call) }.isSuccess) {
                        report("Requested ${kind.label} · $name")
                        return@runOnUiThread
                    }
                }
                val icon=if(kind==Command.WhatsApp.VIDEO) "video camera" else "phone"
                for(pkg in listOf("com.whatsapp","com.whatsapp.w4b")) {
                    val chat=Intent(Intent.ACTION_VIEW,Uri.parse("https://wa.me/$digits")).setPackage(pkg)
                    if(runCatching { host.startActivity(chat) }.isSuccess) {
                        val hint="Tap the $icon in WhatsApp to call $name."
                        report(hint)
                        android.widget.Toast.makeText(host,hint,android.widget.Toast.LENGTH_LONG).show()
                        return@runOnUiThread
                    }
                }
                report("WhatsApp could not open this contact. No SIM call was placed.")
            }
        }.start()
    }

    private fun search(cmd: Command.Person, direct: Boolean, alternatives: List<String>) {
        val token = generation
        val alias=if (cmd.call) host.contactAlias(cmd.name) else null
        val lookup=alias ?: cmd.name
        val followUp=cmd.call && host.confirmFollowUpCall()
        report("Searching contacts…")
        Thread {
            var approximate = false
            val found = runCatching {
                val uri = Uri.withAppendedPath(Phone.CONTENT_FILTER_URI, Uri.encode(lookup))
                val rows = mutableListOf<Pair<String,String>>()
                host.contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME,Phone.NUMBER),null,null,null)?.use {
                    while (rows.size < 20 && it.moveToNext()) {
                        val number = it.getString(1) ?: continue
                        rows.add((it.getString(0) ?: "Contact") to number)
                    }
                }
                if (alias!=null) {
                    approximate=true
                    rows.filter { it.first.trim().equals(alias,true) }
                } else if (cmd.call && cmd.name.any(Char::isLetter) && DirectCalls.destination(cmd,rows)==null) {
                    approximate = true
                    val all = mutableListOf<Pair<String,String>>()
                    host.contentResolver.query(Phone.CONTENT_URI,arrayOf(Phone.DISPLAY_NAME,Phone.NUMBER),null,null,null)?.use {
                        while (it.moveToNext()) {
                            val name = it.getString(0) ?: continue
                            val n = it.getString(1) ?: continue
                            all.add(name to n)
                        }
                    }
                    ContactMatch.candidates(listOf(cmd.name)+alternatives,all).ifEmpty {
                        approximate = false
                        rows
                    }
                } else rows
            }.getOrNull()
            host.runOnUiThread {
                if (generation != token || host.isDestroyed || host.isFinishing ||
                    host.getSystemService(KeyguardManager::class.java).isDeviceLocked) return@runOnUiThread
                if (found == null) return@runOnUiThread report("Unable to read contacts.")
                val matches=if(cmd.call) host.rankChoices(cmd.name,found) else found
                if (matches.isEmpty()) return@runOnUiThread host.missingContact(cmd)
                if (cmd.whatsapp!=null) return@runOnUiThread reviewWhatsApp(cmd.name,cmd.whatsapp,matches,token)
                if (cmd.call && (approximate || followUp || !direct) && matches.size in 1..3 && host.askContact(matches) { chosen ->
                    if (token == generation && !host.getSystemService(KeyguardManager::class.java).isDeviceLocked) {
                        val (name,n) = matches[chosen]
                        host.rememberChoice(cmd.name,name)
                        if (alias==null) host.nameCorrection(cmd.name,name)
                        val number = DirectCalls.destination(Command.Person(name,true),listOf(matches[chosen]))
                        if (direct && number != null) countdown(name,number,token) else dial(n)
                    }
                }) return@runOnUiThread
                if (!approximate && !followUp && direct) DirectCalls.destination(cmd,matches)?.let {
                    countdown(matches.single().first,it,token,learnExact=true)
                    return@runOnUiThread
                }
                report("Found ${matches.size} phone numbers (up to 20)")
                val labels = matches.map { (name,n) -> "$name\n$n" }.toTypedArray()
                val dialog = AlertDialog.Builder(host)
                    .setTitle(if (cmd.call) "Choose a number to dial" else "Matching contacts")
                    .setNegativeButton("Close",null)
                if (cmd.call) dialog.setItems(labels) { _, i -> host.rememberChoice(cmd.name,matches[i].first); dial(matches[i].second) }
                else dialog.setMessage(labels.joinToString("\n\n"))
                picker = dialog.create().also {
                    it.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                    it.show()
                }
            }
        }.start()
    }
}
