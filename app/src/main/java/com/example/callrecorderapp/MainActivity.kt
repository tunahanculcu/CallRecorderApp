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
import android.animation.ValueAnimator
import android.view.View

class MainActivity : Activity() {
    private data class Call(val number: String, val date: Long, val seconds: Long,
                            val type: Int, val account: String)

    private var dark = true
    private var bg = 0
    private var card = 0
    private var muted = 0

    private var textColor = 0

    private var highlight = 0

    private var barColor = 0

    private var green = 0
    private val accent = Color.parseColor("#4F8CFF")
    private val needed = arrayOf(RECORD_AUDIO, READ_CALL_LOG, READ_CONTACTS, READ_PHONE_STATE)
    private lateinit var content: LinearLayout
    private val selected = mutableSetOf<File>()
    private lateinit var bar: LinearLayout
    private lateinit var barTitle: TextView
    private val cards = mutableMapOf<File, View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        buildScreen()
        requestPermissions(needed, 1)
    }

    private fun buildScreen() {
        val systemDark = resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        dark = when (themeMode()) {
            "light" -> false
            "dark" -> true
            else -> systemDark
        }

        fun pick(night: String, day: String) = Color.parseColor(if (dark) night else day)

        bg = pick("#0F1115", "#F3F5F9")
        card = pick("#1A1E26", "#FFFFFF")
        muted = pick("#9AA3B2", "#5F6B7A")
        textColor = pick("#FFFFFF", "#141821")
        highlight = pick("#2B4470", "#D6E4FF")
        barColor = pick("#252B36", "#FFFFFF")
        green = pick("#3DD68C", "#14804A")
        content = column().apply { setPadding(dp(16), dp(24), dp(16), dp(24)) }
        barTitle = label("", 17f, textColor, true)

        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(barTitle, LinearLayout.LayoutParams(0, -2, 1f))
            addView(label("Cancel", 15f, muted, true).apply {
                setPadding(dp(16), dp(8), dp(4), dp(8))
                setOnClickListener { selected.clear(); updateSelection() }
            })
        }
        val buttons = LinearLayout(this).apply {
            addView(pill("Share", accent) { shareSelected() },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
            addView(pill("Exclude", Color.parseColor("#6B7280")) { excludeSelected() },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
            addView(pill("Delete", Color.parseColor("#E5484D")) { deleteSelected() },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        bar = column().apply {
            background = shape(barColor)
            setPadding(dp(18), dp(12), dp(18), dp(18))
            visibility = View.GONE
            addView(header)
            addView(buttons, spaced(10))
        }
        setContentView(column().apply {
            setBackgroundColor(bg)
            fitsSystemWindows = true
            addView(ScrollView(this@MainActivity).apply { addView(content) },
                LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bar, spaced(0).apply { setMargins(dp(12), dp(8), dp(12), dp(12)) })
        })
        window.decorView.setBackgroundColor(bg)

        if (Build.VERSION.SDK_INT >= 30) {
            val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (dark) 0 else light, light)
        }

    }

    override fun onResume() { super.onResume(); render() }
    override fun onPause() { super.onPause(); PlayerView.stop() }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) = render()

    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun render() {

        selected.retainAll { it.exists() }
        cards.clear()
        content.removeAllViews()

        val title = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        title.addView(label("Call Recorder", 30f, textColor, true),
            LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(label(when (themeMode()) { "light" -> "☀ Light"; "dark" -> "☾ Dark"; else -> "◐ Auto" }, 14f, accent, true).apply {
            setPadding(dp(12), dp(10), dp(4), dp(10))
            setOnClickListener { switchTheme() }
        })

        content.addView(title)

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
            green))
        if (packageName !in androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this))
            content.addView(button("Allow notification access (for caller names)") {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })

        content.addView(label("Excluded numbers (${Exceptions.all(this).size})  ›", 14f, accent, true).apply {
            setPadding(0, dp(12), 0, dp(4))
            setOnClickListener { showExceptions() }
        })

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
            val call = if ("-voip-" in file.name) null else calls.filter { t >= it.date - 5000 && t <= it.date + it.seconds * 1000 + 120000 }
                .minByOrNull { Math.abs(t - it.date) }
            content.addView(row(rename(file, call), call), spaced(10))
        }
        updateSelection()
    }

    private fun row(file: File, call: Call?): LinearLayout {
        val voip = "-voip-" in file.name
        val (name, photo) = if (voip) {
            val n = file.nameWithoutExtension.substringAfter("-voip-")
            n to contactPhoto(n.substringBeforeLast(" ("))
        }
        else contact(call?.number.orEmpty())

        val box = column().apply {
            background = shape(if (file in selected) highlight else card)
            setPadding(dp(14), dp(14), dp(14), dp(6))
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

        val avatar = FrameLayout(this).apply {
            background = shape(Color.parseColor(if (dark) "#343B4A" else "#DCE6FA"), true)
            clipToOutline = true
        }
        avatar.addView(label(name.take(1).uppercase(), 20f,
            Color.parseColor(if (dark) "#FFFFFF" else "#2457B8"), true)
            .apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
        if (photo != null) avatar.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageURI(Uri.parse(photo))
        }, FrameLayout.LayoutParams(-1, -1))
        top.addView(avatar, LinearLayout.LayoutParams(dp(50), dp(50)))

        val direction = when (call?.type) {
            Calls.INCOMING_TYPE -> "↙ Incoming"
            Calls.OUTGOING_TYPE -> "↗ Outgoing"
            else -> if (voip) "Internet call" else "Unknown direction"
        }
        val details = listOfNotNull(direction, sim(call?.account),
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(started(file))))
        val info = column().apply { setPadding(dp(12), 0, 0, 0) }
        info.addView(label(name, 16f, textColor, true))
        info.addView(label(details.joinToString("  •  "), 13f, muted))
        top.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(top)

        fun select() {
            if (!selected.remove(file)) selected.add(file)
            fade(box, if (file in selected) highlight else card)
            updateSelection()
        }
        box.setOnLongClickListener { select(); true }
        box.setOnClickListener { if (selected.isNotEmpty()) select() }
        box.addView(PlayerView(this, file, accent, muted) {
            if (selected.isNotEmpty()) { select(); true } else false
        }.apply { tag = "play" })
        cards[file] = box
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

    private fun shareSelected() {
        val uris = ArrayList(selected.map {
            FileProvider.getUriForFile(this, "$packageName.files", it)
        })
        val clip = ClipData.newRawUri("", uris[0])
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "audio/mp4"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Share recordings"))
    }


    private fun deleteSelected() {
        AlertDialog.Builder(this).setMessage("Delete ${selected.size} recording(s)?")
            .setPositiveButton("Delete") { _, _ ->
                PlayerView.stop()
                selected.forEach { it.delete() }
                selected.clear()
                render()
            }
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
    private fun fade(view: View, to: Int) {
        val drawable = view.background as GradientDrawable
        ValueAnimator.ofArgb(drawable.color?.defaultColor ?: card, to).apply {
            duration = 250
            addUpdateListener { drawable.setColor(it.animatedValue as Int) }
            start()
        }
    }

    private fun updateSelection() {
        val selecting = selected.isNotEmpty()
        cards.forEach { (file, view) ->
            if (file !in selected) fade(view, card)
            view.findViewWithTag<View>("play").alpha = if (selecting) 0.3f else 1f
        }
        bar.animate().cancel()
        if (selecting) {
            barTitle.text = "${selected.size} selected"
            if (bar.visibility != View.VISIBLE) {
                bar.alpha = 0f
                bar.translationY = dp(80).toFloat()
                bar.visibility = View.VISIBLE
            }
            bar.animate().alpha(1f).translationY(0f).setDuration(220).start()
        } else if (bar.visibility == View.VISIBLE) {
            bar.animate().alpha(0f).translationY(dp(80).toFloat()).setDuration(180)
                .withEndAction { bar.visibility = View.GONE }.start()
        }
    }

    private fun pill(text: String, color: Int, run: () -> Unit) =
        label(text, 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = shape(color)
            setPadding(0, dp(14), 0, dp(14))
            setOnClickListener { run() }
        }

    private fun switchTheme() {
        val root = window.decorView as android.view.ViewGroup
        val shot = android.graphics.Bitmap.createBitmap(
            root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(shot))

        val overlay = ImageView(this).apply {
            setImageBitmap(shot)
            isClickable = true
        }
        root.addView(overlay, android.view.ViewGroup.LayoutParams(-1, -1))

        val next = when (themeMode()) {
            "auto" -> "light"
            "light" -> "dark"
            else -> "auto"
        }
        getPreferences(MODE_PRIVATE).edit().putString("theme", next).apply()
        selected.clear()
        buildScreen()
        render()

        overlay.animate().alpha(0f).setDuration(400)
            .withEndAction { root.removeView(overlay) }.start()
    }

    private fun excludeSelected() {
        val people = selected.mapNotNull { file ->
            val n = file.nameWithoutExtension
            when {
                "-voip-" in n -> n.substringAfter("-voip-")
                    .takeIf { " (" in it }?.substringBeforeLast(" (")
                n.startsWith("call_") -> null
                else -> n.drop(20).takeIf { it.isNotEmpty() && it != "Unknown caller" }
            }
        }.toSet()
        people.forEach { Exceptions.add(this, it) }
        
        val word = if (people.size == 1) "person" else "people"
        Toast.makeText(this, "Excluded ${people.size} $word", Toast.LENGTH_SHORT).show()
        selected.clear()

        render()
    }

    private fun showExceptions() {
        val numbers = Exceptions.all(this).sorted()
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (numbers.isEmpty()) "No excluded numbers" else "Tap a number to remove it")
            .setPositiveButton("Add number") { _, _ -> addException() }
            .setNegativeButton("Close", null)
        if (numbers.isNotEmpty()) dialog.setItems(numbers.toTypedArray()) { _, i ->
            Exceptions.remove(this, numbers[i])
            render()
            showExceptions()
        }
        dialog.setNeutralButton("Add contacts") { _, _ -> chooseContacts(this) { render(); showExceptions() } }
        dialog.show()
    }

    private fun contactPhoto(name: String): String? {
        if (!has(READ_CONTACTS)) return null
        if (name.none { it.isLetter() }) return contact(name).second
        val c = android.provider.ContactsContract.Contacts.CONTENT_URI
        contentResolver.query(c, arrayOf("photo_thumb_uri"), "display_name = ?", arrayOf(name), null)
            ?.use { if (it.moveToFirst()) return it.getString(0) }
        return null
    }

    private fun addException() {
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            hint = "Phone number"
        }
        AlertDialog.Builder(this).setTitle("Don't record this number").setView(input)
            .setPositiveButton("Add") { _, _ ->
                Exceptions.add(this, input.text.toString())
                render()
                showExceptions()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun themeMode() =
        getPreferences(MODE_PRIVATE).getString("theme", "auto") ?: "auto"
}