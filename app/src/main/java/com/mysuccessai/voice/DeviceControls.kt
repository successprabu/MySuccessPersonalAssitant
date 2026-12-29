package com.mysuccessai.voice

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.view.KeyEvent

object DeviceControls {
    fun media(ctx: Context, op: Op): Boolean {
        val key=when(op) {
            Op.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            Op.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            Op.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            Op.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return false
        }
        return runCatching {
            val audio=ctx.getSystemService(AudioManager::class.java)
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,key))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP,key))
        }.isSuccess
    }

    fun apply(host:Activity, action:DeviceAction):String = runCatching {
        val arg=action.arg
        val system=host.contentResolver
        when(action.op) {
            Op.VOLUME -> {
                val audio=host.getSystemService(AudioManager::class.java)
                val stream=AudioManager.STREAM_MUSIC
                if (audio.isVolumeFixed) return "Media volume is fixed."
                audio.setStreamVolume(stream,(audio.getStreamMaxVolume(stream)*arg.toInt()+50)/100,AudioManager.FLAG_SHOW_UI)
                "Requested media volume $arg%"
            }
            Op.BRIGHTNESS,Op.AUTO -> {
                if (!Settings.System.canWrite(host)) {
                    host.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,Uri.parse("package:"+host.packageName)))
                    return "Allow system settings changes and repeat the command."
                }
                val auto=action.op==Op.AUTO
                check(Settings.System.putInt(system,Settings.System.SCREEN_BRIGHTNESS_MODE,if (auto) 1 else 0))
                if (!auto) check(Settings.System.putInt(system,Settings.System.SCREEN_BRIGHTNESS,(arg.toInt()*255+50)/100))
                if (auto) "Automatic brightness" else "Brightness $arg%"
            }
            Op.MAP -> {
                val dest=Uri.encode(arg)
                runCatching { host.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("google.navigation:q=$dest")).setPackage("com.google.android.apps.maps")) }
                    .onFailure { host.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q=$dest"))) }
                "Check the destination in Maps."
            }
            Op.WIFI, Op.BLUETOOTH -> {
                val wifi=action.op==Op.WIFI
                val pages=listOf(if (wifi) Settings.ACTION_WIFI_SETTINGS else Settings.ACTION_BLUETOOTH_SETTINGS,
                    Settings.ACTION_WIRELESS_SETTINGS,Settings.ACTION_SETTINGS)
                val index=pages.indexOfFirst { page -> runCatching { host.startActivity(Intent(page)) }.isSuccess }
                when(index) {
                    0 -> "Review connection settings."
                    -1 -> "Settings unavailable on this device."
                    else -> "Select " + (if (wifi) "Wi-Fi" else "Bluetooth") + " in Settings."
                }
            }
            Op.HOME -> { host.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); "Home" }
            Op.BACK -> { host.moveTaskToBack(true); "Returned to previous app" }
            Op.RECENTS -> if (VoiceNavigation.active?.global(Op.RECENTS)==true) "Recent apps" else "Start hands-free with Voice navigation."
            Op.UP,Op.DOWN,Op.TAP,Op.SEARCH -> "In a selected app say Hey Success control, then speak the action."
            else -> if (media(host,action.op)) "Media command sent" else "Media controls unavailable"
        }
    }.getOrDefault("This device could not complete the command.")
}
