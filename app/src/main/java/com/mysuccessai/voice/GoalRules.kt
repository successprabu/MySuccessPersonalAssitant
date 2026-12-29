package com.mysuccessai.voice

import org.json.*
import java.time.*
import java.util.UUID

data class Link(val thread:String,val anchor:String) {
    init { require(listOf(thread,anchor).all { it.matches(Regex("[a-f0-9]{1,32}")) }) }
}
enum class Stage(val label:String) {
    ACTIVE("In progress"), WAIT("Waiting"), BLOCKED("Blocked"), APPROVE("Needs approval"),
    HANDOFF("Opened Gmail · verify outcome"), DONE("Completed"), CANCEL("Cancelled")
}
data class Goal(val title:String,val steps:List<String>,val due:LocalDateTime,
    val id:String=UUID.randomUUID().toString(),val index:Int=0,val stage:Stage=Stage.ACTIVE,
    val link:Link?=null,val to:String="",val draft:String="",val notified:Boolean=false,
    val history:List<String> = emptyList(),val conditional:Boolean=false) {
    val closed get()=stage==Stage.DONE || stage==Stage.CANCEL
    val alarm get()=due.takeIf { !closed && !notified && stage!=Stage.HANDOFF }
    val progress get()=if(stage==Stage.DONE) 100 else (100*index/steps.size).coerceAtMost(99)
    fun log(event:String,now:LocalDateTime=LocalDateTime.now())=
        copy(history=(listOf(now.withNano(0).withSecond(0).toString().replace('T',' ')+" · "+event)+history).take(35))
    fun advance():Goal {
        require(!closed && !conditional && stage==Stage.ACTIVE)
        val last=index+1==steps.size
        return copy(index=index+1,stage=if(last) Stage.DONE else Stage.ACTIVE).log("Finished "+steps[index])
    }
    fun checked(raw:String):Goal {
        require(conditional && !closed && stage!=Stage.HANDOFF && link!=null)
        val result=JSONObject(raw)
        require(result.getString("thread")==link.thread && result.getString("anchor")==link.anchor)
        val incoming=result.getInt("incoming")
        val sent=result.getInt("sent")
        require(incoming>=0 && sent>=0)
        return when {
            incoming>0 || sent>0 -> copy(stage=Stage.BLOCKED,index=0,draft="").log("Thread changed · $incoming incoming, $sent sent. Review Gmail.")
            else -> copy(stage=Stage.APPROVE,index=2,draft=draft.ifBlank { SecretaryRules.draft(title,1) })
                .log("No later mail found in linked thread · review draft")
        }
    }
}
object GoalRules {
    private val request=Regex("""(?i)^(?:delegate|create goal|add goal|track goal)\s+(.+)$""")
    private val conditional=Regex("""(?i)^follow[ -]up on (.+?) if (?:nobody replies|no one replies|there is no reply|no reply)[.!?]?$""")
    private val schedule=Regex("""(?i)\s+(?:by |on )?(today|tomorrow|monday|tuesday|wednesday|thursday|friday|saturday|sunday)(?: (?:at )?\d{1,2}(?::\d\d)?(?: ?[ap]m)?)?[.!?]?$""")
    val checks=listOf("Check linked Gmail thread","Prepare one draft if unchanged","Review and open Gmail","Record outcome")
    fun parse(raw:String,now:LocalDateTime):Goal? {
        val follow=conditional.matchEntire(raw.trim())
        val text=(follow ?: request.matchEntire(raw.trim()))?.groupValues?.get(1) ?: return null
        val date=schedule.find(text)
        val title=text.substring(0,date?.range?.first ?: text.length).trim().take(180)
        val at=date?.let { SecretaryRules.followTime(it.value,now) } ?: now.plusDays(1).withSecond(0).withNano(0)
        val steps=if(follow!=null) checks else plan(title)
        return Goal(title,steps,at,conditional=follow!=null)
    }
    fun plan(title:String):List<String> {
        val parts=title.split(Regex("""(?i)\s+then\s+|;""")).map { it.trim() }.filter { it.isNotBlank() }
        return when {
            parts.size>1 -> parts.take(12)
            title.contains("quotation",true) -> listOf("Confirm scope and pricing","Prepare quotation","Review with recipient","Record decision")
            title.contains("meeting",true) -> listOf("Prepare agenda","Review conflicts and materials","Record decisions and owners")
            else -> listOf("Confirm requirements",title,"Verify outcome")
        }
    }
    fun encode(rows:List<Goal>)=JSONArray().apply {
        rows.forEach { g -> put(JSONObject().put("title",g.title).put("steps",JSONArray(g.steps)).put("due",g.due.toString())
            .put("id",g.id).put("index",g.index).put("stage",g.stage.name).put("to",g.to).put("draft",g.draft)
            .put("thread",g.link?.thread.orEmpty()).put("anchor",g.link?.anchor.orEmpty()).put("conditional",g.conditional)
            .put("notified",g.notified).put("history",JSONArray(g.history))) }
    }.toString()
    fun decode(raw:String):List<Goal> {
        val a=JSONArray(raw)
        return List(a.length()) { i ->
            val o=a.getJSONObject(i)
            fun lines(k:String)=o.getJSONArray(k).let { arr -> List(arr.length()) { arr.getString(it) } }
            val thread=o.getString("thread")
            Goal(o.getString("title"),lines("steps"),LocalDateTime.parse(o.getString("due")),o.getString("id"),
                o.getInt("index"),Stage.valueOf(o.getString("stage")),if(thread.isBlank()) null else Link(thread,o.getString("anchor")),
                o.getString("to"),o.getString("draft"),o.getBoolean("notified"),lines("history"),o.getBoolean("conditional"))
        }
    }
}
