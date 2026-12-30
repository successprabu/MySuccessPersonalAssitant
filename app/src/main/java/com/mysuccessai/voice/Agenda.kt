package com.mysuccessai.voice

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.provider.CalendarContract as Cal
import android.view.WindowManager
import android.widget.Toast
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

class Agenda(private val host: Activity, private val tamil: () -> Boolean, private val answer: (String) -> Unit) {
    private var generation = 0
    fun stop() { generation++ }
    fun launch(intent: Intent) {
        runCatching { host.startActivity(intent) }.onFailure {
            Toast.makeText(host,"No compatible app found.",Toast.LENGTH_LONG).show()
        }
    }
    fun create(title: String = "") {
        launch(Intent(Intent.ACTION_INSERT,Cal.Events.CONTENT_URI).putExtra(Cal.Events.TITLE,title.take(160)))
    }
    fun open() {
        if (host.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            AlertDialog.Builder(host).setTitle("Today's agenda")
                .setMessage("Allow calendar access to read today's events from visible calendars on this phone. Titles are processed locally and may be spoken aloud when Speak is on.")
                .setPositiveButton("Continue") { _,_ -> host.requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR),61) }
                .setNegativeButton("Cancel",null).show()
            return
        }
        query(LocalDate.now(),null)
    }
    fun summary(date: LocalDate, done: (String)->Unit) {
        if (host.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            done("Open Today's agenda to grant calendar access.")
        } else query(date,done)
    }
    fun meetings(date:LocalDate,days:Long=1,done:(List<Meeting>)->Unit) {
        if (host.checkSelfPermission(Manifest.permission.READ_CALENDAR)!=PackageManager.PERMISSION_GRANTED) {
            open()
            return
        }
        query(date,null,days,done)
    }
    private fun query(date: LocalDate, done: ((String)->Unit)?,days:Long=1,events:((List<Meeting>)->Unit)?=null) {
        val stamp = ++generation
        val zone = ZoneId.systemDefault()
        Thread {
            val result = runCatching {
                val builder = Cal.Instances.CONTENT_URI.buildUpon()
                for (day in listOf(date.minusDays(1),date.plusDays(days+1)))
                    ContentUris.appendId(builder,day.atStartOfDay(zone).toInstant().toEpochMilli())
                val fields = arrayOf(Cal.Instances.BEGIN,Cal.Instances.END,Cal.Events.TITLE,Cal.Events.ALL_DAY)
                val rows = mutableListOf<Meeting>()
                val status = Cal.Events.STATUS
                val self = Cal.Events.SELF_ATTENDEE_STATUS
                val filter = "${Cal.Calendars.VISIBLE}=1 AND ($status IS NULL OR $status!=${Cal.Events.STATUS_CANCELED}) AND ($self IS NULL OR $self!=${Cal.Attendees.ATTENDEE_STATUS_DECLINED})"
                val cursor = host.contentResolver.query(builder.build(),fields,filter,null,"begin ASC") ?: error("Calendar unavailable")
                cursor.use {
                    while(it.moveToNext()) rows.add(Meeting(it.getLong(0),it.getLong(1),it.getString(2) ?: "Busy",it.getInt(3)==1))
                }
                if (days==1L) OfficeRules.today(rows,date,zone)
                else rows.filter { !it.allDay && it.start<date.plusDays(days).atStartOfDay(zone).toInstant().toEpochMilli() }
            }
            host.runOnUiThread {
                if (generation != stamp || host.isDestroyed || host.isFinishing ||
                    host.getSystemService(KeyguardManager::class.java).isDeviceLocked) return@runOnUiThread
                val rows = result.getOrNull()
                if (rows == null) { (done ?: answer)("Calendar unavailable. Check calendar permission and sync."); return@runOnUiThread }
                if (events!=null) { events(rows); return@runOnUiThread }
                val fmt = DateTimeFormatter.ofPattern("h:mm a",Locale.ENGLISH).withZone(zone)
                val lines = rows.map {
                    val time = if (it.allDay) (if (tamil()) "நாள் முழுவதும்" else "All day")
                        else fmt.format(Instant.ofEpochMilli(it.start.coerceAtLeast(date.atStartOfDay(zone).toInstant().toEpochMilli())))
                    "$time  •  ${it.title.take(120)}"
                }
                if (rows.isEmpty() && done!=null) { done(""); return@runOnUiThread }
                val header = if (rows.isEmpty()) (if (tamil()) "நிகழ்வுகள் இல்லை" else "No visible events")
                    else if (date!=LocalDate.now()) "$date · ${rows.size}" else if (tamil()) "இன்று ${rows.size} நிகழ்வுகள்" else "Today's events: ${rows.size}"
                if (done != null) {
                    done(header+"\n"+lines.take(5).joinToString("\n"))
                    return@runOnUiThread
                }
                answer(header+"\n"+lines.take(5).joinToString("\n"))
                val dialog = AlertDialog.Builder(host).setTitle(header)
                    .setMessage(lines.joinToString("\n\n").ifEmpty { "No visible events. Check calendar sync." })
                    .setPositiveButton("Add event") { _,_ -> create() }
                    .setNeutralButton("Calendar") { _,_ ->
                        launch(Intent(Intent.ACTION_VIEW,Cal.CONTENT_URI.buildUpon().appendPath("time").appendPath(System.currentTimeMillis().toString()).build()))
                    }.setNegativeButton("Close",null).create()
                dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                dialog.show()
            }
        }.start()
    }
}
