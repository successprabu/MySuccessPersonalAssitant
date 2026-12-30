package com.mysuccessai.voice

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.*
import android.os.*
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import android.widget.Toast

class ScreenControl : AccessibilityService() {
    data class Target(val pkg:String,val window:Int)
    companion object {
        var active:ScreenControl?=null
            private set
        private fun prefs(ctx:Context)=ctx.getSharedPreferences("screen_control",Context.MODE_PRIVATE)
        private fun allowed(ctx:Context)=prefs(ctx).getStringSet("apps",emptySet()).orEmpty()
        private fun excluded(pkg:String)=pkg=="android" || pkg.startsWith("com.android.") ||
            pkg.contains("permissioncontroller") || pkg.contains("packageinstaller") ||
            pkg.contains("settings") || pkg.contains("keyguard") || pkg.contains("password")
        fun permits(ctx:Context,pkg:String)=pkg!=ctx.packageName && !excluded(pkg) && pkg in allowed(ctx)
        fun configure(host:Activity) {
            AlertDialog.Builder(host).setTitle("Optional in-app voice controls")
                .setMessage("Android accessibility access allows this service to inspect visible screen content and operate controls. Choose ordinary media or messaging apps only. Leave banking and sensitive apps unchecked. During hands-free, a reviewed workflow or voice shortcut can scroll, tap supported navigation labels or enter a search in a selected app. After a confirmed WhatsApp chat request, one dictated draft can fill the matching empty chat box. Say Send message after reviewing it to send. Nearby voices may trigger actions. Screen contents stay on the phone. Uncheck all apps or disable Screen controls in Accessibility to stop.")
                .setNegativeButton("Cancel",null).setPositiveButton("Choose apps") { _,_ ->
                    val pm=host.packageManager
                    val entries=pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
                        .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
                        .filterNot { it.second==host.packageName || excluded(it.second) }
                        .distinctBy { it.second }.sortedBy { it.first.lowercase() }
                    val selected=allowed(host).toMutableSet()
                    AlertDialog.Builder(host).setTitle("Allow voice controls in")
                        .setMultiChoiceItems(entries.map { it.first+"\n"+it.second }.toTypedArray(),
                            BooleanArray(entries.size) { entries[it].second in selected }) { _,i,on ->
                            if (on) selected.add(entries[i].second) else selected.remove(entries[i].second)
                        }.setNegativeButton("Cancel",null).setPositiveButton("Save") { _,_ ->
                            prefs(host).edit().putStringSet("apps",selected.intersect(entries.map { it.second }.toSet())).apply()
                            if (selected.isNotEmpty() && active==null) runCatching {
                                host.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            }.onFailure { Toast.makeText(host,"Open Accessibility settings",Toast.LENGTH_LONG).show() }
                        }.show()
                }.show()
        }
    }
    override fun onServiceConnected() { active=this }
    override fun onDestroy() { if (active===this) active=null; super.onDestroy() }
    override fun onAccessibilityEvent(event:AccessibilityEvent?) {}
    override fun onInterrupt() { Workflows.cancelScreen() }
    fun launchFrom(target:Target,intent:Intent):Boolean {
        if(this.target()!=target || !permits(this,intent.component?.packageName ?: return false)) return false
        return runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
    private fun ready()=WakeService.current!=null && allowed(this).isNotEmpty() &&
        !getSystemService(KeyguardManager::class.java).isDeviceLocked && getSystemService(PowerManager::class.java).isInteractive
    fun target():Target? {
        if (!ready()) return null
        val root=rootInActiveWindow ?: return null
        val pkg=root.packageName?.toString() ?: return null
        if (pkg !in allowed(this) || excluded(pkg)) return null
        return Target(pkg,root.windowId)
    }
    // A confirmed contact is necessary even when the same WhatsApp window is reused.
    fun draft(target:Target,name:String,text:String?=null,send:Boolean=false):Boolean=runCatching {
        if(target.pkg !in setOf("com.whatsapp","com.whatsapp.w4b") || this.target()!=target) return false
        val root=rootInActiveWindow ?: return false
        val prefix=target.pkg+":id/"
        fun visible(id:String)=root.findAccessibilityNodeInfosByViewId(prefix+id).filter {
            it.isVisibleToUser && it.packageName?.toString()==target.pkg && it.windowId==target.window
        }.singleOrNull()
        val title=visible("conversation_contact_name") ?: visible("conversation_contact") ?: return false
        if(!ChatRules.sameTitle(name,title.text?.toString())) return false
        val field=visible("entry") ?: return false
        if(send) {
            if(text.isNullOrBlank() || !field.isEditable || field.isPassword || field.isShowingHintText ||
                field.text?.toString()!=text) return false
            val button=visible("send") ?: return false
            if(this.target()!=target || !title.refresh() || !ChatRules.sameTitle(name,title.text?.toString()) ||
                !field.refresh() || field.text?.toString()!=text || !button.refresh() ||
                !button.isVisibleToUser || !button.isEnabled || !button.isClickable) return false
            return button.performAction(Node.ACTION_CLICK)
        }
        if(!field.isEditable || !field.isEnabled || field.isPassword ||
            (!field.isShowingHintText && !field.text.isNullOrBlank())) return false
        if(text==null) return true
        if(this.target()!=target || !title.refresh() || !ChatRules.sameTitle(name,title.text?.toString()) ||
            !field.refresh() || (!field.isShowingHintText && !field.text.isNullOrBlank())) return false
        field.performAction(Node.ACTION_SET_TEXT,Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)
        })
    }.getOrDefault(false)

    fun perform(target:Target,act:DeviceAction):Boolean = runCatching {
        if (this.target()!=target) return false
        val root=rootInActiveWindow ?: return false
        if (root.windowId!=target.window || root.packageName?.toString()!=target.pkg) return false
        if (act.op==Op.SEARCH) {
            val field=root.findFocus(Node.FOCUS_INPUT) ?: return false
            if (!field.isEditable || !field.isVisibleToUser || !field.isEnabled || field.isPassword ||
                field.packageName?.toString()!=target.pkg || field.windowId!=target.window ||
                field.text?.isNotBlank()==true && !field.isShowingHintText) return false
            val hint=listOf(field.hintText,field.contentDescription,field.viewIdResourceName)
                .joinToString(" ").lowercase()
            if ("search" !in hint && "தேடு" !in hint) return false
            return field.performAction(Node.ACTION_SET_TEXT,Bundle().apply {
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,act.arg)
            })
        }
        val action=when(act.op) {
            Op.DOWN -> Node.ACTION_SCROLL_FORWARD
            Op.UP -> Node.ACTION_SCROLL_BACKWARD
            Op.TAP -> Node.ACTION_CLICK
            else -> return false
        }
        if (action==Node.ACTION_CLICK && act.arg !in DeviceRules.labels) return false
        val matches=scan(target,root,action)[if(action==Node.ACTION_CLICK) act.arg else "scroll"].orEmpty()
        val node=matches.singleOrNull() ?: return false
        node.performAction(action)
    }.getOrDefault(false)
    // Only stable, uniquely matched navigation labels can be announced.
    fun available():List<String> = runCatching {
        val target=target() ?: return emptyList()
        val root=rootInActiveWindow ?: return emptyList()
        scan(target,root,Node.ACTION_CLICK).filter { (label,nodes) ->
            nodes.size==1 && label in WorkflowRules.taps
        }.keys.take(8)
    }.getOrDefault(emptyList())

    private fun scan(target:Target,root:Node,action:Int):Map<String,Set<Node>> {
        val queue=java.util.ArrayDeque<Node>()
        queue.add(root)
        val matches=linkedMapOf<String,MutableSet<Node>>()
        var budget=400
        while (queue.isNotEmpty() && budget-->0) {
            val node=queue.removeFirst()
            if (node.packageName?.toString()!=target.pkg || node.windowId!=target.window || node.isPassword) continue
            if (node.isVisibleToUser && node.isEnabled) {
                if (action==Node.ACTION_CLICK && node.isClickable && !node.isEditable && !node.isCheckable) {
                    val key=listOfNotNull(node.text,node.contentDescription).map { it.toString().trim().lowercase() }
                        .filter { it.isNotEmpty() }.distinct().singleOrNull()
                    if (key!=null && key in DeviceRules.labels) matches.getOrPut(key) { mutableSetOf() }.add(node)
                } else if (action!=Node.ACTION_CLICK && node.isScrollable && node.actionList.any { it.id==action }) {
                    matches.getOrPut("scroll") { mutableSetOf() }.add(node)
                }
            }
            if (node.childCount>400) return emptyMap()
            for (i in 0 until node.childCount) {
                if (queue.size>=400) return emptyMap()
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return if (queue.isEmpty() && this.target()==target) matches else emptyMap()
    }
}
