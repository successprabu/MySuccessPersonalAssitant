package com.mysuccessai.voice

import android.Manifest.permission.*
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.*
import android.media.*
import android.os.SystemClock
import android.provider.CalendarContract as Cal
import android.widget.Toast

// Only evaluate context while the unlocked activity is visible. No background tracking.
class RoutineContext(private val host:Activity,private val store:MemoryStore) {
    private fun granted(name:String)=host.checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED
    private fun visible()= !host.isFinishing && !host.isDestroyed && host.hasWindowFocus() &&
        !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    private fun location():Location? {
        if (!granted(ACCESS_COARSE_LOCATION)) return null
        val manager=host.getSystemService(LocationManager::class.java)
        return manager.getProviders(true).mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .filter { SystemClock.elapsedRealtimeNanos()-it.elapsedRealtimeNanos in 0..900_000_000_000L }
            .maxByOrNull { it.elapsedRealtimeNanos }
    }
    fun enable(id:Int):Boolean {
        val permission=when(id) {
            78 -> ACCESS_COARSE_LOCATION
            79 -> READ_CALENDAR
            else -> return true
        }
        if (!granted(permission)) {
            Toast.makeText(host,"After granting access, select this routine again to enable it.",Toast.LENGTH_LONG).show()
            host.requestPermissions(arrayOf(permission),181)
            return false
        }
        if (id==78) {
            val here=location()
            if (here==null) {
                Toast.makeText(host,"No recent location. Check Location, open Maps and retry.",Toast.LENGTH_LONG).show()
                return false
            }
            store.rememberPlace(here.latitude,here.longitude)
        }
        return true
    }
    private fun meetingSoon():Boolean {
        val now=System.currentTimeMillis()
        val uri=Cal.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uri,now)
        ContentUris.appendId(uri,now+1800000)
        val where="visible=1 AND allDay=0 AND begin>=? AND (eventStatus IS NULL OR eventStatus!=2) AND (selfAttendeeStatus IS NULL OR selfAttendeeStatus!=2)"
        return host.contentResolver.query(uri.build(),arrayOf(Cal.Instances.BEGIN),where,arrayOf(now.toString()),null)
            ?.use { it.moveToFirst() }==true
    }
    fun check() {
        if (!visible()) return
        if (store.enabled(77)) runCatching {
            val devices=host.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            if (devices.any { it.type in setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_BLE_SPEAKER) }) store.notifyReview(77)
        }
        if (store.enabled(78)) runCatching {
            val here=location() ?: return@runCatching
            val saved=store.place() ?: return@runCatching
            val distance=FloatArray(1)
            Location.distanceBetween(here.latitude,here.longitude,saved[0],saved[1],distance)
            if (distance[0]<=3000) store.notifyReview(78)
        }
        if (store.enabled(79) && granted(READ_CALENDAR)) Thread {
            if (runCatching { meetingSoon() }.getOrDefault(false))
                host.runOnUiThread { if (visible()) runCatching { store.notifyReview(79) } }
        }.start()
    }
}
