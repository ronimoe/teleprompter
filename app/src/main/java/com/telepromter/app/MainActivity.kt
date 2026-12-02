package com.telepromter.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private val bg = 0xFF0E0F12.toInt()
    private val surface = 0xFF1A1C21.toInt()
    private val textCol = 0xFFF2F2F2.toInt()
    private val muted = 0xFF9AA0A6.toInt()
    private val accent = ScriptFormatter.ACCENT

    private lateinit var settings: PrompterSettings
    private lateinit var scriptInput: EditText
    private lateinit var stats: TextView
    private lateinit var permCard: View
    private lateinit var startBtn: Button
    private val handler = Handler(Looper.getMainLooper())
    private var pendingStart = false

    private fun dp(v: Number) = (v.toFloat() * resources.displayMetrics.density).roundToInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = PrompterSettings.load(this)
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        val canOverlay = Settings.canDrawOverlays(this)
        permCard.visibility = if (canOverlay) View.GONE else View.VISIBLE
        if (pendingStart && canOverlay) { pendingStart = false; startPrompter() }
        refreshStartButton()
        refreshClicker()
        ClickerService.lastKeyListener = { desc -> runOnUiThread { showLastKey(desc) } }
    }

    // ---- actions ----------------------------------------------------------------------------

    private fun startPrompter() {
        if (!Settings.canDrawOverlays(this)) {
            pendingStart = true
            requestOverlayPermission()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        saveScriptNow()
        OverlayService.send(this, OverlayService.ACTION_START)
        handler.postDelayed({ refreshStartButton() }, 300)
    }

    private fun stopPrompter() {
        OverlayService.send(this, OverlayService.ACTION_STOP)
        handler.postDelayed({ refreshStartButton() }, 300)
    }

    private fun openCamera() {
        if (!OverlayService.isRunning) startPrompter()
        if (!Settings.canDrawOverlays(this)) return
        try {
            startActivity(Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, "No camera app found", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun requestOverlayPermission() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    private fun refreshStartButton() {
        val running = OverlayService.isRunning
        startBtn.text = if (running) "Stop prompter" else "Start prompter"
        startBtn.setOnClickListener { if (OverlayService.isRunning) stopPrompter() else startPrompter() }
    }

    private fun reloadOverlay() {
        if (OverlayService.isRunning) OverlayService.send(this, OverlayService.ACTION_RELOAD)
    }

    private val saveScript = Runnable { saveScriptNow(); reloadOverlay() }

    private fun saveScriptNow() {
        val text = scriptInput.text.toString()
        PrompterSettings.edit(this) { putString("script", text) }
        settings = settings.copy(script = text)
    }

    private fun updateStats() {
        val words = ScriptFormatter.format(scriptInput.text.toString()).wordCount
        stats.text = "$words words  ·  about ${ScriptFormatter.duration(words, settings.wpm)} at ${settings.wpm} wpm"
    }

    // ---- UI ---------------------------------------------------------------------------------

    private fun buildUi(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(32))
        }

        col.addView(text("Teleprompter", 28f, textCol, bold = true))
        col.addView(text("Your script appears right under the front camera, on top of any camera app, so you look into the lens while you read.", 14f, muted).apply {
            setPadding(0, dp(4), 0, dp(16))
        })

        // Overlay permission card
        permCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0x33FFC94D, dp(14))
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(text("One-time setup", 15f, accent, bold = true))
            addView(text("Allow Teleprompter to \"Appear on top\" (also called \"Display over other apps\") so the text can float above the camera.", 14f, textCol).apply {
                setPadding(0, dp(4), 0, dp(10))
            })
            addView(button("Allow overlay", primary = true) { requestOverlayPermission() })
        }
        col.addView(permCard, spaced(bottom = 16))

        // Script
        col.addView(sectionLabel("Script"))
        scriptInput = EditText(this).apply {
            setText(settings.script)
            setTextColor(textCol)
            setHintTextColor(muted)
            hint = "Paste your script here…"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.TOP or Gravity.START
            minLines = 8
            background = rounded(surface, dp(14))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            backgroundTintList = null
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    updateStats()
                    handler.removeCallbacks(saveScript)
                    handler.postDelayed(saveScript, 500)
                }
            })
        }
        col.addView(scriptInput, spaced())
        stats = text("", 13f, muted).apply { setPadding(dp(4), dp(6), 0, 0) }
        col.addView(stats)
        col.addView(text("Tips: **word** highlights a word. [PAUSE] stops the scrolling until you tap.", 13f, muted).apply {
            setPadding(dp(4), dp(2), 0, dp(18))
        })
        updateStats()

        // Buttons
        startBtn = button("Start prompter", primary = true) {}
        col.addView(startBtn, spaced(bottom = 10))
        col.addView(button("Start + open camera", primary = false) { openCamera() }, spaced(bottom = 22))

        // Settings
        col.addView(sectionLabel("Display"))
        col.addView(slider("Speed", PrompterSettings.MIN_WPM, PrompterSettings.MAX_WPM, 5, settings.wpm, { "$it wpm" }) {
            settings = settings.copy(wpm = it); PrompterSettings.edit(this) { putInt("wpm", it) }; updateStats()
        })
        col.addView(slider("Text size", 16, 44, 1, settings.textSizeSp, { "$it" }) {
            settings = settings.copy(textSizeSp = it); PrompterSettings.edit(this) { putInt("textSizeSp", it) }
        })
        col.addView(slider("Lines shown", 1, 5, 1, settings.visibleLines, { "$it" }) {
            settings = settings.copy(visibleLines = it); PrompterSettings.edit(this) { putInt("visibleLines", it) }
        })
        col.addView(slider("Width", 40, 100, 2, settings.widthPercent, { "$it%" }) {
            settings = settings.copy(widthPercent = it); PrompterSettings.edit(this) { putInt("widthPercent", it) }
        })
        col.addView(slider("Background", 0, 90, 5, settings.opacityPercent, { "$it%" }) {
            settings = settings.copy(opacityPercent = it); PrompterSettings.edit(this) { putInt("opacityPercent", it) }
        })

        @Suppress("DEPRECATION")
        val countdownSwitch = Switch(this).apply {
            text = "3-second countdown before scrolling"
            setTextColor(textCol)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isChecked = settings.countdown
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(accent, 0xFFBBBBBB.toInt()),
            )
            setOnCheckedChangeListener { _, checked ->
                settings = settings.copy(countdown = checked)
                PrompterSettings.edit(this@MainActivity) { putBoolean("countdown", checked) }
                reloadOverlay()
            }
            setPadding(0, dp(8), 0, dp(8))
        }
        col.addView(countdownSwitch, spaced(bottom = 6))
        col.addView(button("Reset strip position", primary = false) {
            PrompterSettings.edit(this) { putInt("offsetX", 0); putInt("offsetY", 0) }
            if (OverlayService.isRunning) OverlayService.send(this, OverlayService.ACTION_RESET_POSITION)
        }, spaced(bottom = 24))

        buildClickerSection(col)

        // How to use
        col.addView(sectionLabel("How to use"))
        col.addView(text(
            "1. Tap Start + open camera, then switch to the front camera.\n" +
                "2. Tap the text to start. Tap again to pause.\n" +
                "3. Drag the text up or down to go back or skip ahead.\n" +
                "4. Buttons: ⏪ back 2 lines · − / + speed · ✥ drag to move the strip · ✕ close.\n" +
                "   Or use a Bluetooth clicker (see above).\n" +
                "5. Read the top line (marked ▶). It's closest to the lens.\n\n" +
                "The strip is only on your screen. It is not recorded in the video.",
            14f, textCol,
        ).apply { setLineSpacing(dp(3).toFloat(), 1f) })

        return ScrollView(this).apply {
            setBackgroundColor(bg)
            fitsSystemWindows = true
            isFillViewport = true
            addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    // ---- Bluetooth clicker --------------------------------------------------------------------

    private lateinit var clickerStatus: TextView
    private lateinit var clickerOnBtn: Button
    private lateinit var lastKeyText: TextView

    private fun buildClickerSection(col: LinearLayout) {
        col.addView(sectionLabel("Bluetooth clicker"))
        clickerStatus = text("", 15f, textCol, bold = true).apply { setPadding(dp(4), 0, 0, dp(10)) }
        col.addView(clickerStatus)

        clickerOnBtn = button("Turn on clicker control", primary = true) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        col.addView(clickerOnBtn, spaced(bottom = 10))

        col.addView(text(
            "Setup (one time):\n" +
                "1. Pair the clicker in your phone's Bluetooth settings.\n" +
                "2. Tap Turn on clicker control → Installed apps → Teleprompter clicker → turn it on.\n" +
                "3. If the switch is greyed out (\"Restricted setting\"): tap App info below → ⋮ (top right) → Allow restricted settings. Then go back to step 2.",
            14f, muted,
        ).apply { setLineSpacing(dp(3).toFloat(), 1f); setPadding(dp(4), 0, 0, dp(10)) })
        col.addView(button("App info", primary = false) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }, spaced(bottom = 16))

        // Mode
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val prompterOnly = radio(
            "Clicker controls the teleprompter",
            "Click: play / pause. Double-click: back 2 lines.\nStart recording with the camera's own button.",
        )
        val syncCamera = radio(
            "Clicker starts recording AND scrolling",
            "One click starts the camera and the scrolling together. Click again to stop both. " +
                "The countdown is recorded as a short lead-in you can trim.",
        )
        group.addView(prompterOnly); group.addView(syncCamera)
        group.check(if (settings.clickerSyncCamera) syncCamera.id else prompterOnly.id)
        group.setOnCheckedChangeListener { _, id ->
            val sync = id == syncCamera.id
            settings = settings.copy(clickerSyncCamera = sync)
            PrompterSettings.edit(this) { putBoolean("clickerSyncCamera", sync) }
        }
        col.addView(group, spaced(bottom = 12))

        lastKeyText = text("", 14f, accent).apply {
            background = rounded(surface, dp(12))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        col.addView(lastKeyText, spaced(bottom = 24))
    }

    private fun radio(title: String, detail: String) = RadioButton(this).apply {
        id = View.generateViewId()
        val t = android.text.SpannableStringBuilder(title).apply {
            setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, 0)
            append("\n")
            val start = length
            append(detail)
            setSpan(android.text.style.ForegroundColorSpan(muted), start, length, 0)
            setSpan(android.text.style.RelativeSizeSpan(0.88f), start, length, 0)
        }
        text = t
        setTextColor(textCol)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        buttonTintList = ColorStateList.valueOf(accent)
        setPadding(dp(8), dp(8), 0, dp(8))
    }

    private fun refreshClicker() {
        val on = ClickerService.isEnabled(this)
        clickerStatus.text = if (on) "✓ Clicker control is on" else "Clicker control is off"
        clickerStatus.setTextColor(if (on) accent else textCol)
        clickerOnBtn.text = if (on) "Clicker settings" else "Turn on clicker control"
        showLastKey(ClickerService.lastKeyDescription)
    }

    private fun showLastKey(desc: String?) {
        lastKeyText.text = when {
            desc != null -> "Last button: $desc"
            ClickerService.isEnabled(this) -> "Test it: press your clicker now. The button it sends will show here."
            else -> "Turn on clicker control, then press your clicker to test it."
        }
    }

    override fun onPause() {
        super.onPause()
        ClickerService.lastKeyListener = null
    }

    private fun slider(
        title: String, min: Int, max: Int, step: Int, value: Int,
        format: (Int) -> String, onChange: (Int) -> Unit,
    ): View {
        val valueLabel = text(format(value), 14f, accent, bold = true)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(text(title, 15f, textCol), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(valueLabel)
        }
        val bar = SeekBar(this).apply {
            this.max = (max - min) / step
            progress = (value - min) / step
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(0xFF3A3D44.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + p * step
                    valueLabel.text = format(v)
                    if (fromUser) { onChange(v); reloadOverlay() }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(10))
            addView(header)
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply {
                marginStart = -dp(12); marginEnd = -dp(12)
            })
        }
    }

    private fun text(s: String, sizeSp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun sectionLabel(s: String) = text(s.uppercase(), 12f, muted, bold = true).apply {
        letterSpacing = 0.1f
        setPadding(dp(4), 0, 0, dp(8))
    }

    private fun button(label: String, primary: Boolean, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (primary) 0xFF111111.toInt() else textCol)
        background = rounded(if (primary) accent else surface, dp(14))
        stateListAnimator = null
        minHeight = dp(52)
        setOnClickListener { onClick() }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius.toFloat()
    }

    private fun spaced(bottom: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { bottomMargin = dp(bottom) }
}
