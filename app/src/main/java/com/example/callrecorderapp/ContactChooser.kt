package com.example.callrecorderapp

import android.app.Activity
import android.app.AlertDialog
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.text.Editable
import android.text.TextWatcher
import android.widget.*

// Searchable list where several contacts can be ticked
fun chooseContacts(activity: Activity, done: () -> Unit) {
    val names = sortedSetOf<String>(String.CASE_INSENSITIVE_ORDER)
    try {
        activity.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME),
            null, null, null)?.use { while (it.moveToNext()) it.getString(0)?.let(names::add) }
    } catch (e: SecurityException) {
        Toast.makeText(activity, "Allow contacts permission first", Toast.LENGTH_SHORT).show()
        return
    }

    val ticked = mutableSetOf<String>()
    var shown = names.toList()
    val list = ListView(activity).apply { choiceMode = ListView.CHOICE_MODE_MULTIPLE }
    fun fill(query: String) {
        shown = names.filter { it.contains(query, true) }
        list.adapter = ArrayAdapter(activity, android.R.layout.simple_list_item_multiple_choice, shown)
        shown.forEachIndexed { i, n -> list.setItemChecked(i, n in ticked) }
    }
    list.setOnItemClickListener { _, _, i, _ ->
        if (list.isItemChecked(i)) ticked.add(shown[i]) else ticked.remove(shown[i])
    }
    val search = EditText(activity).apply { hint = "Search" }
    search.addTextChangedListener(object : TextWatcher {
        override fun afterTextChanged(s: Editable) = fill(s.toString())
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    })
    fill("")

    val box = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(search)
        addView(list)
    }
    AlertDialog.Builder(activity).setTitle("Don't record these people").setView(box)
        .setPositiveButton("Exclude") { _, _ ->
            ticked.forEach { Exceptions.add(activity, it) }
            done()
        }
        .setNegativeButton("Cancel", null).show()
}