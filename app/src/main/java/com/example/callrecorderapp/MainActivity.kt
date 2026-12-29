package com.example.callrecorderapp

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CallLog.Calls
import android.provider.ContactsContract.PhoneLookup
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.view.Gravity
import android.widget.*
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : Activity() {
    private data class Call(val number: String, val date: Long, val seconds: Long,
                            val type: Int, val account: String)

    private val bg = Color.parseColor("#0F1115")
    private val card = Color.parseColor("#1A1E26")
    private val accent = Color.parseColor("#4F8CFF")
    private val muted = Color.parseColor("#9AA3B2")
    private val needed = arrayOf(RECORD_AUDIO, READ_CALL_LOG, READ_CONTACTS, READ_PHONE_STATE)

    private lateinit var content: LinearLayout
    private var player: MediaPlayer? = null
    private var playing: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        content = column().apply { setPadding(dp(16), dp(24), dp(16), dp(24)) }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(bg)
            fitsSystemWindows = true
            addView(content)
        })
        window.decorView.setBackgroundColor(bg)
        requestPermissions(needed, 1)
    }

    override fun onResume() { super.onResume(); render() }
    override fun onPause() { super.onPause(); stopPlayback() }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) = render()

    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun render() {
        content.removeAllViews()
        content.addView(label("Call Recorder", 30f, Color.WHITE, true))

        val service = ComponentName(this, CallRecorderService::class.java)
        val on = (Settings.Secure.getString(contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .split(":").any { ComponentName.unflattenFromString(it) == service }

        if (!needed.all { has(it) }) content.addView(button("Allow permissions") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")))
        })
        if (!on) content.addView(button("Turn on accessibility service") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        if (on && has(RECORD_AUDIO)) content.addView(label("●  Ready to record", 14f,
            Color.parseColor("#3DD68C")))

        val calls = loadCalls()
        val files = getExternalFilesDir(null)?.listFiles { f -> f.extension == "m4a" }
            ?.sortedByDescending { started(it) } ?: emptyList()
        if (files.isEmpty()) content.addView(label("No recordings yet.", 14f, muted), spaced(24))

        var header = ""
        files.forEach { file ->
            val day = dayName(started(file))
            if (day != header) {
                header = day
                content.addView(label(day, 14f, accent, true), spaced(22))
            }
            val t = started(file)
            val call = calls.filter { t >= it.date - 5000 && t <= it.date + it.seconds * 1000 + 120000 }
                .minByOrNull { Math.abs(t - it.date) }
            content.addView(row(rename(file, call), call), spaced(10))
        }
    }

    private fun row(file: File, call: Call?): LinearLayout {
        val (name, photo) = contact(call?.number.orEmpty())
        val box = column().apply {
            background = shape(card)
            setPadding(dp(14), dp(14), dp(14), dp(6))
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

        val avatar = FrameLayout(this).apply {
            background = shape(Color.parseColor("#343B4A"), true)
            clipToOutline = true
        }
        avatar.addView(label(name.take(1).uppercase(), 20f, Color.WHITE, true)
            .apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
        if (photo != null) avatar.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageURI(Uri.parse(photo))
        }, FrameLayout.LayoutParams(-1, -1))
        top.addView(avatar, LinearLayout.LayoutParams(dp(50), dp(50)))

        val direction = when (call?.type) {
            Calls.INCOMING_TYPE -> "↙ Incoming"
            Calls.OUTGOING_TYPE -> "↗ Outgoing"
            else -> "Unknown direction"
        }
        val details = listOfNotNull(direction, sim(call?.account),
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(started(file))))
        val info = column().apply { setPadding(dp(12), 0, 0, 0) }
        info.addView(label(name, 16f, Color.WHITE, true))
        info.addView(label(details.joinToString("  •  "), 13f, muted))
        top.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(top)

        val actions = LinearLayout(this)
        fun action(text: String, run: () -> Unit) = actions.addView(
            label(text, 14f, accent, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(10))
                setOnClickListener { run() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        action(if (playing == file) "■ Stop" else "▶\uFE0E Play") { toggle(file) }
        action("Share") { share(file) }
        action("Delete") { confirmDelete(file) }
        box.addView(actions)
        return box
    }

    private fun loadCalls(): List<Call> {
        if (!has(READ_CALL_LOG)) return emptyList()
        val list = mutableListOf<Call>()
        contentResolver.query(Calls.CONTENT_URI, arrayOf(Calls.NUMBER, Calls.DATE,
            Calls.DURATION, Calls.TYPE, Calls.PHONE_ACCOUNT_ID),
            null, null, "${Calls.DATE} DESC")?.use {
            while (it.moveToNext()) list.add(Call(it.getString(0).orEmpty(), it.getLong(1),
                it.getLong(2), it.getInt(3), it.getString(4).orEmpty()))
        }
        return list
    }

    private fun contact(number: String): Pair<String, String?> {
        if (number.isEmpty()) return "Unknown caller" to null
        if (!has(READ_CONTACTS)) return number to null
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME,
            PhoneLookup.PHOTO_THUMBNAIL_URI), null, null, null)?.use {
            if (it.moveToFirst()) return (it.getString(0) ?: number) to it.getString(1)
        }
        return number to null
    }

    @SuppressLint("MissingPermission")
    private fun sim(account: String?): String? {
        if (account == null || Build.VERSION.SDK_INT < 30 || !has(READ_PHONE_STATE)) return null
        val handle = getSystemService(TelecomManager::class.java)
            .callCapablePhoneAccounts.firstOrNull { it.id == account } ?: return null
        val id = getSystemService(TelephonyManager::class.java).getSubscriptionId(handle)
        val info = getSystemService(SubscriptionManager::class.java)
            .getActiveSubscriptionInfo(id) ?: return null
        return "SIM ${info.simSlotIndex + 1}"
    }

    private val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)

    private fun started(f: File): Long {
        val n = f.nameWithoutExtension
        if (n.startsWith("call_"))
            return n.removePrefix("call_").toLongOrNull() ?: f.lastModified()
        return try {
            stamp.parse(n.take(19))?.time ?: f.lastModified()
        } catch (e: java.text.ParseException) {
            f.lastModified()
        }
    }

    private fun dayName(time: Long): String {
        val format = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault())
        val day = format.format(Date(time))
        val cal = Calendar.getInstance()
        if (day == format.format(cal.time)) return "Today"
        cal.add(Calendar.DATE, -1)
        return if (day == format.format(cal.time)) "Yesterday" else day
    }

    private fun share(file: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "audio/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Share recording"))
    }

    private fun toggle(file: File) {
        val stop = playing == file
        stopPlayback()
        if (!stop) try {
            player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener { stopPlayback(); render() }
                prepare()
                start()
            }
            playing = file
        } catch (e: Exception) {
            Toast.makeText(this, "Can't play this file", Toast.LENGTH_SHORT).show()
        }
        render()
    }

    private fun stopPlayback() { player?.release(); player = null; playing = null }

    private fun confirmDelete(file: File) {
        AlertDialog.Builder(this).setMessage("Delete this recording?")
            .setPositiveButton("Delete") { _, _ -> stopPlayback(); file.delete(); render() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun spaced(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
    private fun button(text: String, run: () -> Unit) =
        Button(this).apply { this.text = text; setOnClickListener { run() } }

    private fun shape(color: Int, oval: Boolean = false) = GradientDrawable().apply {
        setColor(color)
        if (oval) shape = GradientDrawable.OVAL else cornerRadius = dp(18).toFloat()
    }

    private fun rename(file: File, call: Call?): File {
        val audio = getSystemService(android.media.AudioManager::class.java)
        if (call == null || !file.name.startsWith("call_") || !has(READ_CONTACTS) ||
            audio.mode == android.media.AudioManager.MODE_IN_CALL) return file

        val person = contact(call.number).first.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val target = File(file.parentFile, "${stamp.format(Date(started(file)))}-${person.take(60)}.m4a")
        return if (!target.exists() && file.renameTo(target)) target else file
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
}