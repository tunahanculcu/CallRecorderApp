package com.example.callrecorderapp

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup

// Each entry is either a person's name or a phone number
object Exceptions {
    private fun prefs(c: Context) = c.getSharedPreferences("exceptions", Context.MODE_PRIVATE)

    fun all(c: Context): Set<String> =
        prefs(c).getStringSet("numbers", emptySet()).orEmpty().toSet()

    private fun isName(value: String) = value.any { it.isLetter() }

    // Last 10 digits, so 0532... and +90 532... match
    private fun key(number: String) = number.filter { it.isDigit() }.takeLast(10)

    fun add(c: Context, value: String) {
        if (isName(value) || key(value).isNotEmpty()) save(c, all(c) + value.trim())
    }

    fun remove(c: Context, value: String) = save(c, all(c) - value)

    // Accepts a number (phone calls) or a name or number (internet calls)
    fun contains(c: Context, value: String): Boolean {
        val entries = all(c)
        if (isName(value)) return entries.any { it.equals(value.trim(), true) }
        if (key(value).isEmpty()) return false
        if (entries.any { !isName(it) && key(it) == key(value) }) return true
        val name = contactName(c, value) ?: return false
        return entries.any { it.equals(name, true) }
    }

    private fun contactName(c: Context, number: String): String? = try {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        c.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: SecurityException) {
        null
    }

    private fun save(c: Context, values: Set<String>) =
        prefs(c).edit().putStringSet("numbers", values).apply()
}