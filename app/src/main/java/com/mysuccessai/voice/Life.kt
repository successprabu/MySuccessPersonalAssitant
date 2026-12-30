package com.mysuccessai.voice

import android.app.*
import android.text.InputType
import android.view.*
import android.widget.*
import java.time.*
import java.time.format.DateTimeFormatter

class Life(private val host:Activity,private val personal:Personal,private val agenda:Agenda,
           private val speak:(String)->Unit) {
    private val store=MemoryStore(host)
    private val fmt=DateTimeFormatter.ofPattern("EEE d MMM yyyy · h:mm a")
    private fun safe()= !host.isDestroyed && !host.isFinishing && !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    private fun toast(s:String)=Toast.makeText(host,s,Toast.LENGTH_LONG).show()
    private fun load():Household? {
        if(!safe()) return null
        return runCatching { store.household() }.getOrElse { toast("Household records unavailable"); null }
    }
    private fun memories()=runCatching { store.read() }.getOrElse { toast("Memory unavailable"); emptyList() }
    private fun save(old:Household,next:Household):Boolean {
        if(!safe()) return false
        return runCatching {
            check(store.household()==old)
            store.household(next)
            true
        }.getOrElse { toast("Reopen Personal life to check your records before retrying."); false }
    }
    private fun dialog(title:String)=AlertDialog.Builder(host).setTitle(title).setNegativeButton("Close",null)
    private fun show(b:AlertDialog.Builder):AlertDialog {
        val d=b.create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(safe()) d.show()
        return d
    }
    private fun menu(title:String,items:List<String>,action:(Int)->Unit) {
        show(dialog(title).setItems(items.toTypedArray()) { _,i -> if(safe()) action(i) })
    }
    private fun input(label:String,value:String="")=EditText(host).apply {
        hint=label; isSingleLine=true; setText(value); isSaveEnabled=false
        importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }
    private fun amount(value:Long?)=input("Amount in INR",value?.let { BusinessRules.money(it).drop(1) }.orEmpty()).apply {
        inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    }
    private fun form(title:String,vararg views:View,save:()->Boolean) {
        val box=LinearLayout(host).apply {
            orientation=LinearLayout.VERTICAL; setPadding(34,12,34,12)
            views.forEach { addView(it) }
        }
        val d=show(dialog(title).setView(ScrollView(host).apply { addView(box) }).setPositiveButton("Save",null))
        d.getButton(-1)?.setOnClickListener { if(safe() && save()) d.dismiss() }
    }
    fun handle(raw:String):Boolean {
        val text=raw.trim().trimEnd('.','!','?')
        val now=LocalDateTime.now()
        when(text.lowercase()) {
            "personal life","open personal life","home planner","குடும்பம்" -> open()
            "family tasks","family responsibilities","குடும்ப வேலைகள்" -> family()
            "my daily routines","daily routines","தினசரி பணிகள்" -> routines()
            "my schedule","personal schedule","my personal schedule","இன்றைய அட்டவணை" -> schedule(now.toLocalDate(),true)
            "tomorrow's schedule","tomorrow schedule" -> schedule(now.toLocalDate().plusDays(1),true)
            "add family task" -> personal.edit(Memory("",Kind.TASK,owner="Family"))
            "add daily routine" -> personal.edit(Memory("",Kind.TASK,repeat=Repeat.DAILY))
            "add personal appointment" -> personal.edit(Memory("",Kind.TASK,now.plusHours(1).withSecond(0).withNano(0)))
            "add expense","record expense" -> expense()
            "household expenses","my expenses","monthly expenses","வீட்டுச் செலவுகள்" -> spending(YearMonth.now(),true)
            "monthly budget","set monthly budget" -> budget()
            "my bills","pending bills","bill reminders","செலுத்த வேண்டிய பில்கள்" -> bills()
            "add bill","add monthly bill" -> bill(monthly=text.contains("monthly",true))
            else -> {
                val task=LifeRules.task(text,now)
                val entry=LifeRules.expense(text,now.toLocalDate())
                val newBill=Regex("""(?i)^add (monthly )?bill (.+?) (?:of |for )?(?:rupees )?([₹\d,.]+)$""").matchEntire(text)
                when {
                    task!=null -> personal.edit(task)
                    entry!=null -> expense(seed=entry)
                    newBill!=null -> bill(monthly=newBill.groupValues[1].isNotBlank(),title=newBill.groupValues[2],value=BusinessRules.parse(newBill.groupValues[3]))
                    else -> return false
                }
            }
        }
        return true
    }
    fun open() {
        val h=load() ?: return
        val now=LocalDateTime.now()
        val all=memories()
        val spent=h.month(YearMonth.now()).sumOf { it.amount }
        menu("Personal life",listOf("Today's schedule","Tomorrow's schedule","Add personal appointment",
            menuCount("Family tasks",all.count { it.owner.isNotBlank() && !it.done }),
            menuCount("Routines",all.count { it.repeat!=Repeat.ONCE && !it.done }),
            "Birthdays & anniversaries",menuCount("Bills",h.bills.count { !it.paid && it.due<=now }," due"),
            "Add household expense","Monthly spending · "+BusinessRules.money(spent),
            "Budget · "+if(h.budget>0) BusinessRules.money(h.budget) else "Set a target","Manage household data")) {
            when(it) {
                0,1 -> schedule(now.toLocalDate().plusDays(it.toLong()),false)
                2 -> personal.edit(Memory("",Kind.TASK,now.plusHours(1).withSecond(0).withNano(0)))
                3 -> family()
                4 -> routines()
                5 -> personal.browse(all.filter { m -> m.kind.annual },true)
                6 -> bills()
                7 -> expense()
                8 -> spending(YearMonth.now(),false)
                9 -> budget()
                10 -> show(dialog("Clear household finances?").setMessage("Deletes all bills, receipts, household expenses and the budget. Tasks and business data remain.")
                    .setPositiveButton("Delete all") { _,_ -> if(save(h,Household())) toast("Household finances cleared") })
            }
        }
    }
    private fun family() {
        val tasks=memories().filter { it.kind==Kind.TASK && it.owner.isNotBlank() }.sortedBy { it.due ?: LocalDateTime.MAX }
        val people=tasks.map { it.owner }.distinctBy { it.lowercase() }
        menu("Family · local assignments",listOf("Add family task","All open tasks","Completed tasks")+people) { i ->
            when(i) {
                0 -> personal.edit(Memory("",Kind.TASK,owner="Family"))
                1,2 -> personal.browse(tasks.filter { it.done==(i==2) })
                else -> personal.browse(tasks.filter { it.owner.equals(people[i-3],true) })
            }
        }
    }
    private fun routines() {
        val tasks=memories().filter { it.kind==Kind.TASK && it.repeat!=Repeat.ONCE }.sortedBy { it.due }
        menu("Routines",listOf("Add recurring task","Manage assistant prompts")+tasks.map { it.description(LocalDateTime.now()) }) { i ->
            when(i) {
                0 -> personal.edit(Memory("",Kind.TASK,repeat=Repeat.DAILY))
                1 -> personal.routines()
                else -> personal.reviewTask(tasks[i-2])
            }
        }
    }
    private fun schedule(day:LocalDate,read:Boolean) {
        val h=load() ?: return
        val now=LocalDateTime.now()
        val list=memories().filter { !it.done && it.next(now)?.toLocalDate()==day }.sortedBy { it.next(now) }
        val bills=h.bills.filter { !it.paid && it.due.toLocalDate()==day }.sortedBy { it.due }
        agenda.summary(day) { events ->
            if(!safe()) return@summary
            val body=buildString {
                if (list.isNotEmpty()) appendLine("Personal plans · "+list.size)
                list.forEach { appendLine(it.description(now)) }
                if (bills.isNotEmpty()) appendLine("\nBills · "+bills.size)
                bills.forEach { appendLine(it.title+" · "+it.due.format(fmt)) }
                if (events.isNotBlank()) append("\nCalendar\n$events")
            }.trim().ifEmpty { "Nothing scheduled." }
            show(dialog(day.toString()).setMessage(body).setPositiveButton("Tasks") { _,_ -> if(safe()) personal.browse(list) }
                .setNeutralButton("Bills") { _,_ -> bills() })
            if(read) speak(body.take(3200))
        }
    }
    private fun budget() {
        val h=load() ?: return
        val target=amount(h.budget.takeIf { it>0 })
        form("Monthly target",TextView(host).apply { text="One target applies to every month. Leave blank to remove." },target) {
            val n=if(target.text.isBlank()) 0L else BusinessRules.parse(target.text.toString())
            if(n==null) { target.error="Enter a positive INR amount"; return@form false }
            if(!save(h,h.copy(budget=n))) return@form false
            spending(YearMonth.now(),false)
            true
        }
    }
    private fun expense(old:Expense?=null,seed:Expense?=old) {
        val h=load() ?: return
        if(old!=null && old !in h.expenses) return toast("Reopen the expense")
        val name=input("Expense name",seed?.title.orEmpty())
        val price=amount(seed?.amount)
        val categories=LifeRules.categories
        val category=Spinner(host).apply {
            adapter=ArrayAdapter(host,android.R.layout.simple_spinner_dropdown_item,categories)
            setSelection(categories.indexOf(seed?.category).coerceAtLeast(0))
        }
        var day=seed?.day ?: LocalDate.now()
        val date=Button(host).apply {
            text=day.toString()
            setOnClickListener {
                DatePickerDialog(host,{ _,y,m,d -> day=LocalDate.of(y,m+1,d); text=day.toString() },
                    day.year,day.monthValue-1,day.dayOfMonth).apply { datePicker.maxDate=System.currentTimeMillis() }.show()
            }
        }
        form("Household expense",name,price,category,date) {
            val label=name.text.toString().trim()
            val n=BusinessRules.parse(price.text.toString())
            if(label.length !in 1..120) { name.error="Enter 1–120 characters"; return@form false }
            if(n==null) { price.error="Enter a positive INR amount"; return@form false }
            val entry=(old ?: Expense(label,n,"",day)).copy(title=label,amount=n,category=category.selectedItem.toString(),day=day)
            val duplicate=h.expenses.any { it!=old && it.title.equals(label,true) && it.amount==n && it.day==day }
            val next=h.copy(expenses=listOf(entry)+h.expenses.filterNot { it==old })
            val notice=if(duplicate) "A similar entry already exists. Check before saving.\n\n" else ""
            show(dialog("Confirm expense").setMessage(notice+label+" · "+BusinessRules.money(n)+"\n"+entry.category+" · "+day)
                .setPositiveButton("Record") { _,_ -> if(save(h,next)) spending(YearMonth.from(day),false) })
            true
        }
    }
    private fun spending(month:YearMonth,read:Boolean) {
        val h=load() ?: return
        val body=h.summary(month)
        show(dialog("Household · $month").setMessage(body).setPositiveButton("Details") { _,_ ->
            if (!safe()) return@setPositiveButton
            val items=h.month(month).sortedByDescending { it.day }
            menu("Expenses · $month",listOf("Add expense","Edit monthly target","Choose month")+items.map {
                it.title+" · "+BusinessRules.money(it.amount)+"\n"+it.day+" · "+it.category
            }) { i ->
                when(i) {
                    0 -> expense()
                    1 -> budget()
                    2 -> {
                        val months=(h.expenses.map { YearMonth.from(it.day) }+YearMonth.now()).distinct().sortedDescending()
                        menu("Choose month",months.map { it.toString() }) { spending(months[it],false) }
                    }
                    else -> {
                        val entry=items[i-3]
                        val linked=h.bills.any { it.id==entry.bill }
                        val undoable= !linked || h.expenses.first { it.bill==entry.bill }==entry
                        val b=dialog(entry.title).setMessage(BusinessRules.money(entry.amount)+" · "+entry.day+
                            (entry.cycle?.let { "\nBill due "+it.format(fmt) }.orEmpty())+
                            if(!undoable) "\nUndo later payments on this bill first." else "")
                        if(entry.bill.isEmpty()) b.setNeutralButton("Edit") { _,_ -> expense(entry) }
                        if(undoable) b.setPositiveButton(if(linked) "Undo payment" else "Delete") { _,_ ->
                            show(dialog(if(linked) "Remove expense and restore bill due date?" else "Remove this expense?")
                                .setPositiveButton("Confirm") { _,_ -> if(save(h,h.undo(entry))) spending(month,false) })
                        }
                        show(b)
                    }
                }
            }
        }.setNeutralButton("Previous month") { _,_ -> spending(month.minusMonths(1),false) })
        if(read) speak(body)
    }
    fun bills() {
        val h=load() ?: return
        val rows=h.bills.sortedWith(compareBy<Bill> { it.paid }.thenBy { it.due })
        val now=LocalDateTime.now()
        menu("Bills · upcoming and overdue",listOf("Add a bill")+rows.map {
            val state=when { it.paid -> "Paid"; it.due<=now -> "Overdue"; it.monthly -> "Monthly"; else -> "Upcoming" }
            it.title+" · "+BusinessRules.money(it.amount)+"\n"+state+" · "+it.due.format(fmt)
        }) { i ->
            if(i==0) { bill(); return@menu }
            val b=rows[i-1]
            val body=b.due.format(fmt)+" · "+BusinessRules.money(b.amount)+
                if(b.paid) "\nPaid. Undo through the expense history." else "\nMark paid only after payment. This records one expense today. No money moves."+
                    if(b.monthly) "\nNext due "+b.advance().due.format(fmt) else ""
            val view=dialog(b.title).setMessage(body)
            if(!b.paid) view.setPositiveButton("Mark paid") { _,_ ->
                if(save(h,h.pay(b,LocalDate.now()))) bills()
            }
            view.setNeutralButton("Manage") { _,_ ->
                if(!safe()) return@setNeutralButton
                val options=if(b.paid) listOf("Delete bill") else listOf("Delete bill","Edit bill")
                menu(b.title,options) {
                    if(it==1) bill(b) else show(dialog("Delete bill and stop alerts?").setMessage("Previously recorded expenses remain.")
                        .setPositiveButton("Delete") { _,_ -> if(save(h,h.copy(bills=h.bills-b))) bills() })
                }
            }
            show(view)
        }
    }
    private fun bill(old:Bill?=null,monthly:Boolean=false,title:String="",value:Long?=null) {
        val h=load() ?: return
        if(old!=null && old !in h.bills) return toast("Reopen the bill")
        val name=input("Bill name",old?.title ?: title)
        val price=amount(old?.amount ?: value)
        val repeat=CheckBox(host).apply { text="Repeat monthly after payment"; isChecked=old?.monthly ?: monthly }
        var due=old?.due ?: LocalDate.now().plusDays(2).atTime(9,0)
        val date=Button(host).apply {
            text=due.format(fmt)
            setOnClickListener {
                DatePickerDialog(host,{ _,y,m,d ->
                    TimePickerDialog(host,{ _,hour,min ->
                        due=LocalDateTime.of(y,m+1,d,hour,min)
                        text=due.format(fmt)
                    },due.hour,due.minute,false).show()
                },due.year,due.monthValue-1,due.dayOfMonth).show()
            }
        }
        form("Bill reminder",name,price,date,repeat,TextView(host).apply {
            text="Private alerts a day before and when due. Android may delay them. Unpaid bills stay open until you mark them paid."
        }) {
            val label=name.text.toString().trim()
            val n=BusinessRules.parse(price.text.toString())
            if(label.length !in 1..120) { name.error="Enter 1–120 characters"; return@form false }
            if(n==null) { price.error="Enter a positive INR amount"; return@form false }
            if(h.bills.any { it!=old && !it.paid && it.title.equals(label,true) && it.due.toLocalDate()==due.toLocalDate() }) {
                name.error="A bill with this name and date exists"; return@form false
            }
            val same=old?.due==due
            val b=(old ?: Bill(label,n,due)).copy(title=label,amount=n,due=due,monthly=repeat.isChecked,
                anchor=if(old!=null && old.due.toLocalDate()==due.toLocalDate()) old.anchor else due.dayOfMonth,
                warned=if(same) old!!.warned else due.minusDays(1)<=LocalDateTime.now(),notified=same && old!!.notified)
            if(!save(h,h.copy(bills=listOf(b)+h.bills.filterNot { it==old }))) return@form false
            if(!store.notificationsReady()) personal.permission() else bills()
            true
        }
    }
}
