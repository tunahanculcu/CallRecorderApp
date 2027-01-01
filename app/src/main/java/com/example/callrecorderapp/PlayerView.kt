package com.example.callrecorderapp

import android.content.Context
import android.content.res.ColorStateList
import android.media.*
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.io.File

class PlayerView(context: Context, private val file: File, accent: Int, muted: Int,
                 private val intercept: () -> Boolean) : FrameLayout(context) {

    companion object {
        private var player: MediaPlayer? = null
        private var playing: File? = null
        private var active: PlayerView? = null

        fun stop() {
            player?.release(); player = null; playing = null
            active?.show(false, true); active = null
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun text(value: String, color: Int, run: (() -> Unit)? = null) = TextView(context).apply {
        text = value
        textSize = 14f
        setTextColor(color)
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(10), dp(8), dp(10))
        if (run != null) setOnClickListener { if (!intercept()) run() }
    }

    private val play = text("▶\uFE0E Play", accent) { start() }
    private val seek = SeekBar(context).apply {
        progressTintList = ColorStateList.valueOf(accent)
        thumbTintList = ColorStateList.valueOf(accent)
    }
    private val elapsed = text("0:00", muted)
    private val total = text("0:00", muted)
    private val pause = text("❚❚", accent) { pauseOrResume() }
    private val controls = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private val tick = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (active !== this@PlayerView) return
            seek.progress = p.currentPosition
            elapsed.text = time(p.currentPosition)
            postDelayed(this, 200)
        }
    }

    init {
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        line.addView(text("-5", accent) { skip(-5000) })
        line.addView(seek, LinearLayout.LayoutParams(0, -2, 1f))
        line.addView(text("+5", accent) { skip(5000) })
        val times = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        times.addView(elapsed)
        times.addView(pause, LinearLayout.LayoutParams(0, -2, 1f))
        times.addView(total)
        controls.addView(line)
        controls.addView(times)
        addView(controls, LayoutParams(-1, -2))
        addView(play, LayoutParams(-1, -2))

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) { player?.seekTo(value); elapsed.text = time(value) }
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })

        // The list was redrawn while this file was playing
        if (playing == file) { active = this; bind(); show(true, false) }
        else show(false, false)
    }

    private fun time(ms: Int): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }

    private fun show(open: Boolean, animate: Boolean) {
        if (animate) (parent?.parent as? ViewGroup)?.let { TransitionManager.beginDelayedTransition(it) }
        controls.visibility = if (open) View.VISIBLE else View.GONE
        play.visibility = if (open) View.GONE else View.VISIBLE
        if (!animate) return
        val target: View = if (open) seek else play
        target.scaleX = if (open) 0.15f else 1.6f
        target.alpha = 0f
        target.animate().scaleX(1f).alpha(1f).setDuration(350).start()
    }

    private fun bind() {
        val p = player ?: return
        seek.max = p.duration
        seek.progress = p.currentPosition
        total.text = time(p.duration)
        elapsed.text = time(p.currentPosition)
        pause.text = if (p.isPlaying) "❚❚" else "▶\uFE0E"
        p.setOnCompletionListener { stop() }
        removeCallbacks(tick)
        post(tick)
    }

    private fun start() {
        stop()
        try {
            val p = MediaPlayer()
            player = p
            p.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            p.setDataSource(file.absolutePath)
            p.prepare()
            useSpeaker(p)
            p.start()
            playing = file
            active = this
            bind()
            show(true, true)
        } catch (e: Exception) {
            stop()
            Toast.makeText(context, "Can't play this file", Toast.LENGTH_SHORT).show()
        }
    }

    // Force the loudspeaker unless headphones are connected
    private fun useSpeaker(p: MediaPlayer) {
        if (android.os.Build.VERSION.SDK_INT < 28) return
        val outputs = context.getSystemService(AudioManager::class.java)
            .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val headphones = intArrayOf(AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        if (outputs.any { it.type in headphones }) return
        p.setPreferredDevice(outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER })
    }

    private fun pauseOrResume() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.start()
        pause.text = if (p.isPlaying) "❚❚" else "▶\uFE0E"
    }

    private fun skip(ms: Int) {
        val p = player ?: return
        val to = (p.currentPosition + ms).coerceIn(0, p.duration)
        p.seekTo(to)
        seek.progress = to
        elapsed.text = time(to)
    }
}