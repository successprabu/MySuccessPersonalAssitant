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
    fun relationships() {
        menu("Relationships and pronunciations",listOf("Add alias or relationship","Review saved names")) {
            if(it==0) edit(Memory("",Kind.ALIAS)) else browse(rows().orEmpty().filter { row->row.kind==Kind.ALIAS })
        }
    }
    fun reviewAlias(heard:String,name:String) {
        val mapping="$heard means $name"
        if(ConversationRules.mapping(mapping)!=null) edit(Memory(mapping,Kind.ALIAS))
        else toast("Use Add alias to enter a valid name.")
    }
    fun teachName() { edit(suggestion ?: Memory("",Kind.ALIAS)) }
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
        menu(menuCount("Personal memory",list.size),listOf(
            "Remember something","Search or ask a question","Browse & edit memories",
            "Add reminder or commitment","Pending commitments","Birthdays & anniversaries",
            "Morning briefing","Evening briefing","Daily alerts  •  "+(if (store.daily) "On" else "Off"),
            "Clear all personal memory","Contact aliases","Add contact alias","Review last name correction","My day","Manage routines")) { index ->
            when(index) {
                0 -> edit(Memory(""))
                1 -> question()
                2 -> browse(list)
                3 -> edit(Memory("",Kind.TASK,LocalDateTime.now().plusHours(1).withSecond(0).withNano(0)))
                4 -> tasks()
                5 -> browse(list.filter { it.kind.annual },true)
                6,7 -> brief(index==7)
                8 -> dialog("Daily alerts").setMessage("Toggle both plan prompts at ${store.time(72)} and ${store.time(73)}. Change times in Manage routines. Tap one to review. Android may delay notifications.")
                    .setPositiveButton(if (store.daily) "Disable" else "Enable") { _,_ ->
                        store.daily = !store.daily
                        if (store.daily) permission()
                        toast(if (store.daily) "Daily prompts enabled" else "Daily prompts off")
                    }.display()
                13 -> planner()
                14 -> routines()
                10 -> browse(list.filter { it.kind==Kind.ALIAS })
                11 -> edit(Memory("",Kind.ALIAS))
                12 -> suggestion?.let { edit(it) } ?: toast("No recent correction to review")
                9 -> dialog("Delete all personal memories?").setMessage("This also cancels your personal reminders and all routines including any saved area. Mail follow-ups are separate.")
                    .setPositiveButton("Delete all") { _,_ -> if (save(emptyList())) { store.clearRoutines(); suggestion=null; toast("Personal memory cleared") } }.display()
            }
        }
    }

    fun reviewTask(row:Memory) { browse(listOf(row)) }
    fun tasks() {
        val list = rows() ?: return
        browse(list.filter { !it.done && it.kind == Kind.TASK }.sortedBy { it.due ?: LocalDateTime.MAX })
    }
    fun due() {
        val now = LocalDateTime.now()
        val list = rows() ?: return
        browse(list.filter { row -> row.next(now)?.let { it <= now } == true })
    }
    fun browse(list: List<Memory>, annual: Boolean = false) {
        val now = LocalDateTime.now()
        val d = dialog(if (annual) "Birthdays & anniversaries" else "Select to edit or delete")
        if (list.isEmpty()) d.setMessage("No matching entries.")
        else d.setItems(list.map { it.description(now) }.toTypedArray()) { _,i ->
            val row = list[i]
            if (row.kind != Kind.TASK) edit(row)
            else menu("Commitment",listOf(if (row.done) "Reopen" else if (row.repeat==Repeat.ONCE) "Mark complete" else "Complete & schedule next","Edit or delete")) {
                if (it==1) edit(row) else {
                    val all = rows() ?: return@menu
                    if (save(all.map { m -> if (m.id==row.id) m.toggle(LocalDateTime.now()) else m })) toast("Updated")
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

    fun edit(record: Memory) {
        val list = rows() ?: return
        val exists = list.any { it.id == record.id }
        val box = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL; setPadding(22,8,22,8) }
        val content = field("Enter a fact, preference or task").apply { setText(record.text); minLines=2 }
        val kind = Spinner(host).apply {
            adapter = ArrayAdapter(host,android.R.layout.simple_spinner_dropdown_item,Kind.values().map { it.label })
            setSelection(record.kind.ordinal)
        }
        val owner=field("Optional family member · local label only").apply { setText(record.owner) }
        val frequency=Spinner(host).apply {
            adapter=ArrayAdapter(host,android.R.layout.simple_spinner_dropdown_item,Repeat.values().map { "Commitment · "+it.label })
            setSelection(record.repeat.ordinal)
        }
        kind.onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent:AdapterView<*>?) {}
            override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long) {
                owner.visibility=if(position==Kind.TASK.ordinal) View.VISIBLE else View.GONE
                frequency.visibility=if (position==Kind.TASK.ordinal) View.VISIBLE else View.GONE
            }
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
            text=if (record.kind==Kind.ALIAS) "Enter nickname means contact name, for example Mum means Anita Kumar. Use the full name saved in Contacts. Calls using this shortcut require confirmation." else "Birthdays and anniversaries repeat yearly. Mark a repeating task complete to schedule its next alert. Other notes have no date. Avoid passwords, payment details and verification codes."
            setPadding(20,14,20,14)
        }
        for (v in listOf(kind,content,owner,frequency,dateButton,remove,hints)) box.addView(v,-1,-2)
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
            if (record.followUp && value=="Follow up ·") { content.error="Enter a follow-up topic"; return@setOnClickListener }
            if (value.isBlank()) { content.error="Enter some text"; return@setOnClickListener }
            val date = if (category.annual || category == Kind.TASK) due else null
            val cadence=if (category==Kind.TASK) Repeat.values()[frequency.selectedItemPosition] else Repeat.ONCE
            if (cadence!=Repeat.ONCE && (date==null || (cadence==Repeat.WEEKDAYS && date.dayOfWeek.value>5))) {
                toast("Select a start date and time matching the repeat schedule."); return@setOnClickListener
            }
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
            val updated = record.copy(text=value,kind=category,due=date,repeat=cadence,
                owner=if(category==Kind.TASK) owner.text.toString().trim().take(80) else "",
                followUp=record.followUp && category==Kind.TASK,
                done=record.done && category==Kind.TASK && date==record.due,
                completed=record.completed.takeIf { category==Kind.TASK && date==record.due },
                notified=record.notified.takeIf { date==record.due && category==record.kind })
            if (all.any { it.id!=record.id && it.kind==category && it.owner.equals(updated.owner,true) && it.text.equals(value,true) && it.due==date }) {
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

    private val contextChecks=RoutineContext(host,store)
    fun checkContext() = contextChecks.check()

    fun planner() {
        val all=rows() ?: return
        val now=LocalDateTime.now()
        val open=all.filter { it.kind==Kind.TASK && !it.done }
        val late=open.count { it.due?.isBefore(now)==true }
        val requests=Suggestions.rows(all).size
        menu(menuCount("My day",late," overdue"),listOf("Morning plan","Evening review",
            menuCount("Review requests",requests),menuCount("Tasks & follow-ups",open.size),
            "Add a commitment","Weekly review","Manage routines","Missed call follow-ups","Tracked mail")) {
            when(it) {
                0,1 -> brief(it==1)
                2 -> requests()
                3 -> tasks()
                4 -> edit(Memory("",Kind.TASK))
                5 -> weekly()
                6 -> routines()
                7 -> {
                    val names=CallStore(host).rows().filter { it.missed }.map { it.name }.distinct()
                    if (names.isEmpty()) toast("No missed call alerts captured today.")
                    else menu("Create a callback task",names) { i -> edit(Memory("Missed call · Call back "+names[i],Kind.TASK)) }
                }
                8 -> tracked()
            }
        }
    }

    private fun tracked() {
        val saved=MailStore.tracked(host)
        if (saved.isEmpty()) return toast("Use Track follow-up on a mail item first.")
        menu("Tracked mail",saved.map { it.second }) { i ->
            val item=saved[i]
            menu(item.second,listOf("Create a separate reminder","Finish mail tracking")) {
                if (it==0) edit(Memory("Mail · "+item.second,Kind.TASK))
                else MailStore.save(host,MailStore.tracked(host).filterNot { row -> row.first==item.first })
            }
        }
    }

    fun requests() {
        val items=Suggestions.rows(rows() ?: return)
        if (items.isEmpty()) {
            dialog("No suggestions").setMessage("Only available previews are checked. Enable Messages or Mail previews and notification access. Removed previews may disappear.").display()
            return
        }
        menu("Review requests",items.map { c ->
            listOfNotNull(c.proposal.reason,c.proposal.date,c.proposal.time).joinToString(" · ")+"\n"+c.source
        }) { i ->
            val c=items[i]
            val p=c.item
            fun available()=unlocked() && !p.dismissed && (MessageFeed.current(p) || MailStore.current(p))
            if (!available()) { toast("Preview expired"); return@menu }
            val guess=c.proposal
            val whenText=listOfNotNull(guess.date,guess.time).joinToString(" ").ifEmpty { "No clear date or time" }
            val due=guess.due?.takeIf { it>LocalDateTime.now() }
            val note=if (due==null) "Choose a future date and time for an alert." else "Check the suggested time before saving."
            dialog(c.source).setMessage(p.subject+"\n"+p.body.take(750)+"\n\n"+guess.reason+" · "+whenText+"\n"+note)
                .setNeutralButton("Dismiss") { _,_ -> if (available()) { p.dismissed=true; requests() } }
                .setPositiveButton("Review task") { _,_ ->
                    if (available()) edit(Memory(c.source+" · "+p.body.take(180),Kind.TASK,due,id=c.id))
                    else toast("Preview expired")
                }.display()
        }
    }

    fun weekly() {
        val all=rows() ?: return
        val now=LocalDateTime.now()
        val week=now.toLocalDate().minusDays(6)
        val done=all.filter { it.kind==Kind.TASK && it.completed?.toLocalDate()?.let { d -> d>=week && d<=now.toLocalDate() }==true }
        val open=all.filter { it.kind==Kind.TASK && !it.done }.sortedBy { it.due ?: LocalDateTime.MAX }
        val body=buildList {
            if (done.isNotEmpty()) add("Tasks completed in 7 days · ${done.size}")
            addAll(done.take(5).map { it.text })
            if (open.isNotEmpty()) add("Still open · ${open.size}")
            addAll(open.take(6).map { PlannerRules.group(it,now)+" · "+it.description(now) })
            val tracked=MailStore.tracked(host).size
            if (tracked>0) add("Mail follow-ups · $tracked")
        }.joinToString("\n").ifBlank { "Nothing to review this week." }
        dialog("Weekly review").setMessage(body).setPositiveButton("Review tasks") { _,_ -> tasks() }.display()
        speak(body.take(3500))
    }

    fun dates() { browse(rows().orEmpty().filter { it.kind.annual },true) }
    fun routines(selected:Int?=null) {
        if (!unlocked()) return
        val ids=store.routines.keys.toList()
        val notes=mapOf(
            72 to "Every day · Today's plan",73 to "Every day · Unfinished work and tomorrow",
            74 to "Check incoming message and email previews locally. Private alerts at most every 15 minutes. Enable previews separately.",
            75 to "Monday to Friday · Check open work and follow-ups",76 to "Fridays · Last seven days",
            77 to "When Bluetooth audio is connected, prompt to review your day.",
            78 to "Save your current approximate location encrypted on this phone. Prompt to review tasks within 3 km using a recent location. Disabling deletes the saved area.",
            79 to "Check visible calendars for meetings starting within 30 minutes and prompt to review your plan.")
        fun configureRoutine(id:Int) {
            val active=store.enabled(id)
            val info=if (id>=77) " Checked while MySuccess PA is open, at most one alert per hour." else " Android may delay alerts."
            fun apply(on:Boolean,time:LocalTime?=null) {
                if (!unlocked()) return
                runCatching {
                    if (on && !contextChecks.enable(id)) return
                    store.configure(id,on,time)
                    if (on) permission()
                    toast(if (on) "Routine enabled" else "Routine off")
                }.onFailure { toast("Check routine permissions and try again.") }
            }
            val d=dialog(store.routines.getValue(id)).setMessage(notes.getValue(id)+info)
            if (active) d.setNeutralButton("Disable") { _,_ -> apply(false) }
            if (id in store.times) d.setPositiveButton(if (active) "Change time" else "Set time") { _,_ ->
                val t=store.time(id)
                TimePickerDialog(host,{ _,h,m -> apply(true,LocalTime.of(h,m)) },t.hour,t.minute,false).show()
            } else if (!active) d.setPositiveButton("Enable") { _,_ -> apply(true) }
            d.display()
        }
        if(selected!=null && selected in ids) return configureRoutine(selected)
        menu("Private routine prompts",ids.map { id ->
            val state=if (!store.enabled(id)) "Off" else if (id in store.times) store.time(id).toString() else "On"
            store.routines[id]+"  ·  "+state
        }) { i -> configureRoutine(ids[i]) }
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
        val completed = list.count { it.kind==Kind.TASK && it.done }
        val lines = mutableListOf(
            summaryCounts((if (ta) "நிலுவை பணிகள்" else "Open tasks") to pending.size,
                (if (ta) "முடித்தவை" else "Completed") to completed),
            summaryCounts((if (ta) "தவறிய அழைப்புகள்" else "Missed alerts today") to missed,
                (if (ta) "புதிய செய்திகள்" else "New message previews") to messages,
                (if (ta) "முக்கிய மின்னஞ்சல்கள்" else "Priority mail") to important,
                (if (ta) "தொடர் பணிகள்" else "Follow-ups") to follow))
        val focus=store.focus()
        if(focus.isNotEmpty()) {
            val suggestions=Recommendations.collect(host,store,now,focus)
            val picks=suggestions.values.mapNotNull { it.firstOrNull() }.take(3)
            if(picks.isNotEmpty()) lines += (if(ta) "கவனிக்க வேண்டியவை" else "Suggested next steps")+"\n"+picks.joinToString("\n")
        }
        val groups=pending.groupBy { PlannerRules.group(it,now) }
        val suggestions=Suggestions.rows(list)
        val finished=list.count { it.kind==Kind.TASK && it.completed?.toLocalDate()==now.toLocalDate() }
        if (evening && finished>0) lines += if (ta) "இன்று முடித்தவை: $finished" else "Tasks completed today: $finished"
        lines += groups.entries.joinToString("  ·  ") { it.key+" "+it.value.size }
        lines += pending.take(5).map { PlannerRules.group(it,now)+" · "+it.description(now) }
        if (suggestions.isNotEmpty()) {
            lines += "Requests to review: ${suggestions.size}"
            lines += suggestions.take(3).map { listOfNotNull(it.source,it.proposal.reason,it.proposal.date,it.proposal.time).joinToString(" · ") }
        }
        lines += MailStore.tracked(host).take(3).map { "Mail follow-up · "+it.second }
        if (evening) lines += pending.filter { it.due?.toLocalDate()==date }.dropWhile { it in pending.take(5) }.take(3).map { "Tomorrow · "+it.description(now) }
        runCatching { store.household() }.getOrNull()?.let { h ->
            val count=h.bills.count { !it.paid && it.due.toLocalDate()<=date }
            if (count>0) lines += if (ta) "நிலுவை பில்கள் · $count" else "Household bills due through $date · $count"
        }
        lines += annual.take(5).map { it.description(now) }
        agenda.summary(date) { meetings ->
            if (!unlocked()) return@summary
            if (meetings.isNotBlank()) {
                lines += if (evening) (if (ta) "நாளைய நிகழ்வுகள்" else "Tomorrow's agenda") else (if (ta) "இன்றைய நிகழ்வுகள்" else "Today's agenda")
                lines += meetings
            }
            val body = lines.filter { it.isNotBlank() }.joinToString("\n\n").ifEmpty {
                if (ta) "புதிய தகவல்கள் இல்லை." else "Nothing to report."
            }
            dialog(heading).setMessage(body).setNeutralButton("My day") { _,_ -> planner() }.setPositiveButton("Tasks") { _,_ -> tasks() }.display()
            speak(body.take(3500))
        }
    }

    fun handle(text: String): Boolean {
        val s = NaturalLanguage.normalize(text)
        if (CallRules.task(s)!=null) return false
        val entry = MemoryRules.capture(text,LocalDateTime.now())
        when {
            s in listOf("my day","open planner","open my day","என் நாள்") -> planner()
            s in listOf("review requests","show deadlines","show requests","review deadlines") -> requests()
            s in listOf("weekly review","review my week") -> weekly()
            s=="add routine" || s=="new routine" -> edit(Memory("",Kind.TASK,repeat=Repeat.DAILY))
            s in listOf("my routines","manage routines","open routines") -> routines()
            s in setOf("show my relationships","manage relationships") -> relationships()
            s.startsWith("who is my ") && aliases(s.removePrefix("who is ")).size==1 ->
                aliases(s.removePrefix("who is ")).singleOrNull()?.let(speak)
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
            s in listOf("morning plan","plan my day","morning briefing","daily briefing","காலை சுருக்கம்") -> brief(false)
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
