package com.mysuccessai.voice

import android.app.Activity
import android.app.AlertDialog
import android.text.Editable
import android.text.TextWatcher
import android.view.WindowManager
import android.widget.*

internal fun Activity.openUserGuide() {
    val topics = assets.open("user_guide.txt").bufferedReader().use { it.readText() }
        .trim().removePrefix("# ").split("\n# ").map {
            it.substringBefore('\n') to it.substringAfter('\n').trim().replace("\n", "\n\n")
        }
    val search = EditText(this).apply {
        hint = "Search topics and commands"
        setSingleLine()
    }
    val results = ListView(this)
    val empty = TextView(this).apply { text = "No matches. Try a shorter search." }
    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val pad = (20 * resources.displayMetrics.density).toInt()
        setPadding(pad, 0, pad, 0)
        addView(search, -1, -2)
        addView(empty, -1, -2)
        addView(results, -1, -2)
        results.emptyView = empty
    }
    fun filter(query: String) {
        val matches = topics.filter { (title, text) ->
            title.contains(query, true) || text.contains(query, true)
        }
        results.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, matches.map { it.first })
        results.setOnItemClickListener { _, _, index, _ ->
            val (title, text) = matches[index]
            AlertDialog.Builder(this).setTitle(title).setMessage(text)
                .setPositiveButton("Back to topics", null).show()
        }
    }
    filter("")
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = filter(s.toString().trim())
    })
    val guide = AlertDialog.Builder(this).setTitle("User Guide").setView(body)
        .setNegativeButton("Close", null).create()
    guide.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    guide.show()
}
