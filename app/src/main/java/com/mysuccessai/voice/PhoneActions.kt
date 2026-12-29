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
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.MediaStore
import java.util.Locale

class PhoneActions(private val host: Activity, private val report: (String) -> Unit) {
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

    fun run(cmd: Command) {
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
                is Command.Person -> number(cmd)?.let { dial(it) } ?: search(cmd)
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
        else launch(intent, "Opened " + target.name.lowercase(Locale.ROOT))
    }

    private fun launch(intent: Intent, message: String) {
        try {
            host.startActivity(intent)
            report(message)
        } catch (_: ActivityNotFoundException) {
            report("No compatible app installed.")
        } catch (_: SecurityException) {
            report("This action is blocked by the phone.")
        }
    }

    private fun number(cmd: Command.Person) = cmd.name.replace(Regex("[ -]"), "")
        .takeIf { cmd.call && it.matches(Regex("[+]?\\d{3,15}")) }

    private fun dial(n: String) {
        if (!n.matches(Regex("[+0-9() .-]+"))) return report("Open Contacts to review this number.")
        launch(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel",n,null)), "Review the number in Phone before calling.")
    }

    private fun search(cmd: Command.Person) {
        val token = generation
        report("Searching contacts…")
        Thread {
            val matches = runCatching {
                val uri = Uri.withAppendedPath(Phone.CONTENT_FILTER_URI, Uri.encode(cmd.name))
                val rows = linkedSetOf<Pair<String,String>>()
                host.contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME,Phone.NUMBER),null,null,null)?.use {
                    while (rows.size < 20 && it.moveToNext()) {
                        val number = it.getString(1) ?: continue
                        rows.add((it.getString(0) ?: "Contact") to number)
                    }
                }
                rows.toList()
            }.getOrNull()
            host.runOnUiThread {
                if (generation != token || host.isDestroyed || host.isFinishing ||
                    host.getSystemService(KeyguardManager::class.java).isDeviceLocked) return@runOnUiThread
                if (matches == null) return@runOnUiThread report("Unable to read contacts.")
                if (matches.isEmpty()) return@runOnUiThread report("No matching phone numbers. Try a shorter name.")
                report("Found ${matches.size} phone numbers (up to 20)")
                val labels = matches.map { (name,n) -> "$name\n$n" }.toTypedArray()
                val dialog = AlertDialog.Builder(host)
                    .setTitle(if (cmd.call) "Choose a number to dial" else "Matching contacts")
                    .setNegativeButton("Close",null)
                if (cmd.call) dialog.setItems(labels) { _, i -> dial(matches[i].second) }
                else dialog.setMessage(labels.joinToString("\n\n"))
                picker = dialog.show()
            }
        }.start()
    }
}
