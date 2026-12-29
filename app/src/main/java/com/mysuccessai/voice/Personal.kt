package com.mysuccessai.voice

import android.app.*
import android.content.pm.PackageManager
import android.os.Build
import android.view.*
import android.widget.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

class Personal(private val host: Activity, private val agenda: Agenda,
               private val tamil: () -> Boolean, private val mode: () -> Mode,
               private val speak: (String) -> Unit, private val ask: (String,List<String>) -> Unit) {
    private val store = MemoryStore(host)
    private fun unlocked() = !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    private fun toast(s: String) = Toast.makeText(host,s,Toast.LENGTH_LONG).show()
    private fun dialog(title: String) = AlertDialog.Builder(host).setTitle(title).setNegativeButton("Close",null)
    private fun AlertDialog.Builder.display(): AlertDialog {
        val d = create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.show()
        return d
    }
    private fun menu(title: String, labels: List<String>, select: (Int)->Unit) {
        dialog(title).setItems(labels.toTypedArray()) { _,i -> if (unlocked()) select(i) }.display()
    }
    private fun rows(): List<Memory>? {
        if (!unlocked()) return null
        return runCatching { store.read() }.getOrElse { toast("Cannot unlock saved memory. No changes made."); null }
    }
    private fun save(list: List<Memory>): Boolean {
        if (!unlocked()) return false
        return runCatching { store.write(list); true }.getOrElse { toast("Could not save or schedule. Check Memory."); false }
    }
    fun permission() {
        if (store.notificationsReady()) return
        if (Build.VERSION.SDK_INT >= 33 && host.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            host.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),71)
        else toast("Enable Personal reminders in Android notification settings.")
    }
    private var suggestion:Memory?=null
    fun forgetSuggestion() { suggestion=null }
    fun suggest(heard:String,saved:String) {
        val value="$heard means $saved"
        if (ConversationRules.mapping(value)!=null) suggestion=Memory(value,Kind.ALIAS)
    }
    fun aliases(name:String):List<String> = rows().orEmpty().filter { it.kind==Kind.ALIAS }
        .mapNotNull { ConversationRules.mapping(it.text) }.filter { it.first.equals(name,true) }.map { it.second }.distinct()
    fun remindReply(label:String,minutes:Long) {
        edit(Memory("Reply to "+label.take(100),Kind.TASK,LocalDateTime.now().plusMinutes(minutes).withSecond(0).withNano(0)))
    }
    fun dashboard() {
        val list = rows() ?: return
        menu("Personal memory  •  ${list.size}",listOf(
            "Remember something","Search or ask a question","Browse & edit memories",
            "Add reminder or commitment","Pending commitments","Birthdays & anniversaries",
            "Morning briefing","Evening briefing","Daily alerts  •  "+(if (store.daily) "On" else "Off"),
            "Clear all personal memory","Contact aliases","Add contact alias","Review last name correction")) { index ->
            when(index) {
                0 -> edit(Memory(""))
                1 -> question()
                2 -> browse(list)
                3 -> edit(Memory("",Kind.TASK,LocalDateTime.now().plusHours(1).withSecond(0).withNano(0)))
                4 -> tasks()
                5 -> browse(list.filter { it.kind.annual },true)
                6,7 -> brief(index==7)
                8 -> dialog("Daily alerts").setMessage("Show private prompts around 7 AM and 8 PM local time. Tap one to review. Android may delay notifications.")
                    .setPositiveButton(if (store.daily) "Disable" else "Enable") { _,_ ->
                        store.daily = !store.daily
                        if (store.daily) permission()
                        toast(if (store.daily) "Daily prompts enabled" else "Daily prompts off")
                    }.display()
                10 -> browse(list.filter { it.kind==Kind.ALIAS })
                11 -> edit(Memory("",Kind.ALIAS))
                12 -> suggestion?.let { edit(it) } ?: toast("No recent correction to review")
                9 -> dialog("Delete all personal memories?").setMessage("This also cancels your personal reminders and briefing prompts. Mail follow-ups are separate.")
                    .setPositiveButton("Delete all") { _,_ -> if (save(emptyList())) { store.daily=false; suggestion=null; toast("Personal memory cleared") } }.display()
            }
        }
    }

    fun tasks() {
        val list = rows() ?: return
        browse(list.filter { !it.done && it.kind == Kind.TASK }.sortedBy { it.due ?: LocalDateTime.MAX })
    }
    fun due() {
        val now = LocalDateTime.now()
        val list = rows() ?: return
        browse(list.filter { row -> row.next(now)?.let { it <= now } == true })
    }
    private fun browse(list: List<Memory>, annual: Boolean = false) {
        val now = LocalDateTime.now()
        val d = dialog(if (annual) "Birthdays & anniversaries" else "Select to edit or delete")
        if (list.isEmpty()) d.setMessage("No matching entries.")
        else d.setItems(list.map { it.description(now) }.toTypedArray()) { _,i ->
            val row = list[i]
            if (row.kind != Kind.TASK) edit(row)
            else menu("Commitment",listOf(if (row.done) "Reopen" else "Mark complete","Edit or delete")) {
                if (it==1) edit(row) else {
                    val all = rows() ?: return@menu
                    if (save(all.map { m -> if (m.id==row.id) m.copy(done=!m.done) else m })) toast("Updated")
                }
            }
        }
        if (annual) d.setPositiveButton("Add date") { _,_ -> edit(Memory("",Kind.BIRTHDAY)) }
        d.display()
    }
    private fun field(h: String) = EditText(host).apply {
        hint = h
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        filters = arrayOf(android.text.InputFilter.LengthFilter(1200))
        setPadding(40,24,40,24)
    }

    private fun edit(record: Memory) {
        val list = rows() ?: return
        val exists = list.any { it.id == record.id }
        val box = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL; setPadding(22,8,22,8) }
        val content = field("Enter a fact, preference or task").apply { setText(record.text); minLines=2 }
        val kind = Spinner(host).apply {
            adapter = ArrayAdapter(host,android.R.layout.simple_spinner_dropdown_item,Kind.values().map { it.label })
            setSelection(record.kind.ordinal)
        }
        var due = record.due
        val dateButton = Button(host).apply { isAllCaps=false }
        fun refresh() {
            dateButton.text = due?.format(DateTimeFormatter.ofPattern("dd MMM yyyy, h:mm a",Locale.ENGLISH)) ?: "Choose date and time"
        }
        refresh()
        dateButton.setOnClickListener {
            val time = due ?: LocalDateTime.now().plusHours(1)
            DatePickerDialog(host,{ _,year,month,day ->
                TimePickerDialog(host,{ _,h,m ->
                    due = LocalDateTime.of(year,month+1,day,h,m)
                    refresh()
                },time.hour,time.minute,false).show()
            },time.year,time.monthValue-1,time.dayOfMonth).show()
        }
        val remove = Button(host).apply { text="Remove date"; isAllCaps=false; setOnClickListener { due=null; refresh() } }
        val hints = TextView(host).apply {
            text=if (record.kind==Kind.ALIAS) "Enter nickname means contact name, for example Mum means Anita Kumar. Use the full name saved in Contacts. Calls using this shortcut require confirmation." else "Birthdays and anniversaries repeat yearly. Dated commitments notify once. Other notes have no date. Avoid passwords, payment details and verification codes."
            setPadding(20,14,20,14)
        }
        for (v in listOf(kind,content,dateButton,remove,hints)) box.addView(v,-1,-2)
        val builder = dialog(if (exists) "Edit memory" else "Save on this phone?").setView(ScrollView(host).apply { addView(box) })
            .setPositiveButton("Save",null)
        if (exists) builder.setNeutralButton("Delete") { _,_ ->
            dialog("Delete this entry?").setPositiveButton("Delete") { _,_ ->
                rows()?.let { if (save(it.filterNot { r -> r.id==record.id })) toast("Deleted") }
            }.display()
        }
        val d = builder.display()
        d.getButton(-1).setOnClickListener {
            val value = content.text.toString().trim()
            val category = Kind.values()[kind.selectedItemPosition]
            if (value.isBlank()) { content.error="Enter some text"; return@setOnClickListener }
            val date = if (category.annual || category == Kind.TASK) due else null
            if (category.annual && date==null) { toast("Select the date and time first."); return@setOnClickListener }
            if (category==Kind.TASK && date!=null && date<=LocalDateTime.now() && date!=record.due) {
                toast("Select a future time."); return@setOnClickListener
            }
            val all = rows() ?: return@setOnClickListener
            if (category==Kind.ALIAS) {
                val alias=ConversationRules.mapping(value)
                if (alias==null) { content.error="Use nickname means full contact name"; return@setOnClickListener }
                if (all.any { it.kind==Kind.ALIAS && it.id!=record.id &&
                    ConversationRules.mapping(it.text)?.first?.equals(alias.first,true)==true }) {
                    content.error="Alias already exists. Edit the saved entry."; return@setOnClickListener
                }
            }
            val updated = record.copy(text=value,kind=category,due=date,
                done=record.done && category==Kind.TASK && date==record.due,
                notified=record.notified.takeIf { date==record.due && category==record.kind })
            if (all.any { it.id!=record.id && it.kind==category && it.text.equals(value,true) && it.due==date }) {
                toast("Already saved."); return@setOnClickListener
            }
            if (save(listOf(updated)+all.filterNot { it.id==record.id })) {
                d.dismiss()
                if (category==Kind.ALIAS) suggestion=null
                toast("Saved on this phone")
                if (date!=null) permission()
            }
        }
    }

    private fun question() {
        val input = field("What is my son's name?")
        dialog("Search personal memory").setView(input).setPositiveButton("Search") { _,_ ->
            recall(input.text.toString().trim())
        }.display()
    }
    private fun recall(q: String) {
        val matches = MemoryRules.search(q,rows() ?: return,3)
        if (matches.isEmpty()) { speak(if (tamil()) "பொருத்தமான பதிவு இல்லை." else "No matching memory. Try a name or keyword."); return }
        val now = LocalDateTime.now()
        val facts = matches.map { it.description(now) }
        val d = dialog("Matching memories").setMessage(facts.joinToString("\n\n"))
            .setNeutralButton("Edit") { _,_ -> browse(matches) }
        if (mode()!=Mode.PHONE) d.setPositiveButton("Ask AI") { _,_ ->
            dialog("Share with ${mode().title}?").setMessage((listOf(q)+facts).joinToString("\n\n"))
                .setPositiveButton("Send once") { _,_ -> if (unlocked()) ask(q,facts) }.display()
        }
        d.display()
        if (mode()==Mode.PHONE) speak(facts.joinToString("\n").take(3500))
    }

    fun brief(evening: Boolean) {
        val now = LocalDateTime.now()
        val list = rows() ?: return
        val date = now.toLocalDate().plusDays(if(evening) 1 else 0)
        val pending = list.filter { it.kind==Kind.TASK && !it.done }.sortedBy { it.due ?: LocalDateTime.MAX }
        val annual = list.filter { it.kind.annual && it.next(now)?.toLocalDate()?.let { d -> d<=date.plusDays(6) }==true }
        val missed = CallStore(host).rows().count { it.missed }
        val follow = MailStore.tracked(host).size
        val messages = MessageFeed.rows(InboxView.ALL).count { !it.reviewed }
        val important = MailStore.rows().count { OfficeRules.priority(it.title+" "+it.body) }
        val ta = tamil()
        val heading = if (evening) (if (ta) "மாலை சுருக்கம்" else "Evening review") else (if (ta) "காலை சுருக்கம்" else "Morning briefing")
        val lines = mutableListOf(
            if (ta) "நிலுவை பணிகள்: ${pending.size}. முடித்தவை: ${list.count { it.done }}." else "Open tasks: ${pending.size} • Completed: ${list.count { it.done }}",
            if (ta) "தவறிய அழைப்புகள்: $missed. புதிய செய்திகள்: $messages. முக்கிய மின்னஞ்சல்கள்: $important. தொடர் பணிகள்: $follow."
            else "Missed alerts today: $missed • New message previews: $messages • Priority mail: $important • Follow-ups: $follow")
        lines += pending.take(5).map { it.description(now) }
        lines += annual.take(5).map { it.description(now) }
        agenda.summary(date) { meetings ->
            if (!unlocked()) return@summary
            lines += if (evening) (if (ta) "நாளைய நிகழ்வுகள்" else "Tomorrow's agenda") else (if (ta) "இன்றைய நிகழ்வுகள்" else "Today's agenda")
            lines += meetings
            val body = lines.joinToString("\n\n")
            dialog(heading).setMessage(body).setPositiveButton("Tasks") { _,_ -> tasks() }.display()
            speak(body.take(3500))
        }
    }

    fun handle(text: String): Boolean {
        val s = NaturalLanguage.normalize(text)
        if (CallRules.task(s)!=null) return false
        val entry = MemoryRules.capture(text,LocalDateTime.now())
        when {
            s=="show contact aliases" -> browse(rows().orEmpty().filter { it.kind==Kind.ALIAS })
            s=="save that pronunciation" || s=="remember that pronunciation" ->
                suggestion?.let { edit(it) } ?: toast("No recent correction to review")
            (s.startsWith("remember ") || s.startsWith("learn ")) && ConversationRules.mapping(s)!=null -> {
                val (alias,target)=ConversationRules.mapping(s)!!
                edit(Memory("$alias means $target",Kind.ALIAS))
            }
            entry!=null -> edit(entry)
            s in listOf("memory","open memory","my memories","நினைவுகள்") -> dashboard()
            s in listOf("pending tasks","my tasks","my reminders","நிலுவை பணிகள்") -> tasks()
            s in listOf("morning briefing","daily briefing","காலை சுருக்கம்") -> brief(false)
            s in listOf("evening briefing","evening review","மாலை சுருக்கம்") -> brief(true)
            s.startsWith("recall ") || s.startsWith("search memory ") || s.startsWith("ask memory ") ->
                recall(s.substringAfter("memory ").removePrefix("recall "))
            s.matches(Regex("(?:(?:who|what|when) (?:is|are)|(?:who|what|when)['’]s) my .+")) && s!="what is my battery percentage" -> recall(s)
            s.startsWith("என் ") && (s.endsWith("யார்") || s.endsWith("என்ன")) -> recall(s)
            else -> return false
        }
        return true
    }
}
