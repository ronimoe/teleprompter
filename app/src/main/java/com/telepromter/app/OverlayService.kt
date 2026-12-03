package com.telepromter.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import kotlin.math.roundToInt

/**
 * Foreground service that shows the prompter strip as a floating window just under the
 * front-camera cutout, on top of whatever camera app is open. Screen overlays are not part
 * of the camera's video, so the text never ends up in the recording.
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_START = "start"
        const val ACTION_STOP = "stop"
        const val ACTION_TOGGLE_VISIBLE = "toggle"
        const val ACTION_RELOAD = "reload"
        const val ACTION_RESET_POSITION = "reset_position"

        private const val CHANNEL = "prompter"
        private const val NOTIF_ID = 1

        @Volatile var isRunning = false
            private set

        /** The running service, so the clicker service can drive the strip. */
        @Volatile var instance: OverlayService? = null
            private set

        /** Our own app is in front (the user may be typing the script), so the strip lets go of the keys. */
        @Volatile var appInFront = false
            private set

        fun setAppInFront(inFront: Boolean) {
            appInFront = inFront
            instance?.updateKeyFocus()
        }

        fun send(ctx: Context, action: String) {
            val i = Intent(ctx, OverlayService::class.java).setAction(action)
            if (action == ACTION_START) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }

    private lateinit var wm: WindowManager
    private var root: LinearLayout? = null
    private lateinit var prompter: PrompterView
    private lateinit var playBtn: ImageView
    private lateinit var wpmLabel: TextView
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var settings: PrompterSettings
    private var autoX = 0
    private var autoY = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startAsForeground()
                if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
                if (root == null) createOverlay() else reload()
                root?.visibility = View.VISIBLE
                keysReleased = false
                updateKeyFocus()
            }
            ACTION_STOP -> stopSelf()
            ACTION_TOGGLE_VISIBLE -> root?.let {
                if (it.visibility == View.VISIBLE) { prompter.stop(); it.visibility = View.GONE }
                else { it.visibility = View.VISIBLE; keysReleased = false }
                updateKeyFocus()
                updateNotification()
            }
            ACTION_RELOAD -> if (root != null) reload()
            ACTION_RESET_POSITION -> if (root != null) {
                PrompterSettings.edit(this) { putInt("offsetX", 0); putInt("offsetY", 0) }
                settings = PrompterSettings.load(this)
                position()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) {
            (backCallback as? OnBackInvokedCallback)?.let { root?.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(it) }
        }
        root?.let { wm.removeView(it) }
        root = null
        isRunning = false
        instance = null
        super.onDestroy()
    }

    // ---- Bluetooth clicker -------------------------------------------------------------------

    fun isStripVisible() = root?.visibility == View.VISIBLE

    private val clickerKeys = ClickerKeys(this)

    /** The user pressed Back while the strip held the keys: let go until the strip is tapped. */
    private var keysReleased = false

    /**
     * While the strip is open it takes key focus, so a Bluetooth clicker's presses come to it
     * instead of the camera app, with no Accessibility service. It lets go when hidden, when
     * our own app is in front (so the script can be typed), and after Back until the strip is
     * tapped again.
     */
    fun updateKeyFocus() {
        val r = root ?: return
        val wantsKeys = r.visibility == View.VISIBLE && !keysReleased && !appInFront
        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            if (wantsKeys) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
            else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (params.flags != flags) {
            params.flags = flags
            wm.updateViewLayout(r, params)
        }
    }

    private fun releaseKeys() {
        if (keysReleased) return
        keysReleased = true
        updateKeyFocus()
        Toast.makeText(this, "Clicker paused. Tap the text to use it again.", Toast.LENGTH_SHORT).show()
    }

    /** Back arrives as an OnBackInvokedCallback on Android 13+ with predictive back. */
    private val backCallback: Any? =
        if (Build.VERSION.SDK_INT >= 33) OnBackInvokedCallback { releaseKeys() } else null

    fun clickerToggle() = prompter.toggle()

    /** Double-click: undo the toggle the first click did, then jump back two lines. */
    fun clickerUndoAndRewind() {
        prompter.toggle()
        prompter.rewind()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (root != null) position()
    }

    // ---- overlay window ---------------------------------------------------------------------

    private fun dp(v: Number) = (v.toFloat() * resources.displayMetrics.density).roundToInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun createOverlay() {
        settings = PrompterSettings.load(this)

        prompter = PrompterView(this).apply {
            listener = object : PrompterView.Listener {
                override fun onPlayingChanged(playing: Boolean) {
                    playBtn.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
                    controls.alpha = if (playing) 0.45f else 1f
                }
            }
        }

        playBtn = iconButton(R.drawable.ic_play) { prompter.toggle() }
        wpmLabel = TextView(this).apply {
            setTextColor(0xCCFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            minWidth = dp(56)
        }
        val moveBtn = iconButton(R.drawable.ic_move) {}
        moveBtn.setOnTouchListener(dragListener)

        controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(iconButton(R.drawable.ic_rewind) { prompter.rewind() })
            addView(iconButton(R.drawable.ic_minus) { changeWpm(-10) })
            addView(playBtn)
            addView(iconButton(R.drawable.ic_plus) { changeWpm(+10) })
            addView(wpmLabel)
            addView(moveBtn)
            addView(iconButton(R.drawable.ic_close) { stopSelf() })
        }

        val bg = GradientDrawable().apply { cornerRadius = dp(18).toFloat() }
        root = object : LinearLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (clickerKeys.onKey(event)) return true
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) releaseKeys()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }

            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_DOWN && keysReleased) {
                    keysReleased = false
                    updateKeyFocus()
                }
                return super.dispatchTouchEvent(ev)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            addView(prompter, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(controls, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)))
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

        applySettings(scriptChanged = true)
        wm.addView(root, params)
        if (Build.VERSION.SDK_INT >= 33) {
            root?.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback as OnBackInvokedCallback,
            )
        }
        position()
        isRunning = true
        instance = this
    }

    private lateinit var controls: LinearLayout
    private var loadedScript: String? = null

    private fun reload() {
        val old = settings
        settings = PrompterSettings.load(this)
        applySettings(scriptChanged = settings.script != loadedScript)
        if (old.widthPercent != settings.widthPercent) position()
        else root?.let { wm.updateViewLayout(it, params) }
        updateKeyFocus()
    }

    private fun applySettings(scriptChanged: Boolean) {
        val s = settings
        prompter.setTextSizeSp(s.textSizeSp)
        prompter.visibleLines = s.visibleLines
        prompter.wpm = s.wpm
        prompter.countdownEnabled = s.countdown
        if (scriptChanged) {
            prompter.setScript(ScriptFormatter.format(s.script))
            loadedScript = s.script
        }
        (root?.background as? GradientDrawable)?.setColor(((s.opacityPercent * 255 / 100) shl 24) or 0x000000)
        wpmLabel.text = "${s.wpm} wpm"
    }

    private fun changeWpm(delta: Int) {
        val v = (settings.wpm + delta).coerceIn(PrompterSettings.MIN_WPM, PrompterSettings.MAX_WPM)
        PrompterSettings.edit(this) { putInt("wpm", v) }
        settings = settings.copy(wpm = v)
        prompter.wpm = v
        wpmLabel.text = "$v wpm"
    }

    /**
     * Places the window directly below the front-camera cutout (punch-hole), centred on it.
     * Falls back to just below the status bar on phones without a cutout.
     */
    private fun position() {
        val metrics = wm.currentWindowMetrics
        val bounds = metrics.bounds
        val insets = metrics.windowInsets
        val screenW = bounds.width()

        val cutoutRect = insets.displayCutout?.boundingRectTop?.takeIf { !it.isEmpty }
        val top = cutoutRect?.bottom
            ?: insets.getInsets(WindowInsets.Type.statusBars()).top
        val cutoutCenterOffset = cutoutRect?.let { it.centerX() - screenW / 2 } ?: 0

        val width = screenW * settings.widthPercent / 100
        val maxX = (screenW - width) / 2
        autoX = cutoutCenterOffset.coerceIn(-maxX, maxX)
        autoY = top + dp(2)

        params.width = width
        params.x = (autoX + settings.offsetX).coerceIn(-maxX, maxX)
        params.y = (autoY + settings.offsetY).coerceAtLeast(0)
        root?.let { wm.updateViewLayout(it, params) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private val dragListener = View.OnTouchListener { _, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartRawX = e.rawX; dragStartRawY = e.rawY
                dragStartX = params.x; dragStartY = params.y
            }
            MotionEvent.ACTION_MOVE -> {
                params.x = dragStartX + (e.rawX - dragStartRawX).roundToInt()
                params.y = (dragStartY + (e.rawY - dragStartRawY).roundToInt()).coerceAtLeast(0)
                root?.let { wm.updateViewLayout(it, params) }
            }
            MotionEvent.ACTION_UP -> {
                val ox = params.x - autoX
                val oy = params.y - autoY
                PrompterSettings.edit(this) { putInt("offsetX", ox); putInt("offsetY", oy) }
                settings = settings.copy(offsetX = ox, offsetY = oy)
            }
        }
        true
    }
    private var dragStartRawX = 0f
    private var dragStartRawY = 0f
    private var dragStartX = 0
    private var dragStartY = 0

    private fun iconButton(icon: Int, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        setColorFilter(0xE6FFFFFF.toInt())
        val p = dp(9)
        setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        setOnClickListener { onClick() }
    }

    // ---- notification -----------------------------------------------------------------------

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Teleprompter", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        fun pi(action: String, code: Int) = PendingIntent.getService(
            this, code, Intent(this, OverlayService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val hidden = root?.visibility == View.GONE
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Teleprompter is on")
            .setContentText(if (hidden) "Hidden. Tap Show to bring it back." else "Tap to edit the script")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, if (hidden) "Show" else "Hide", pi(ACTION_TOGGLE_VISIBLE, 1)).build())
            .addAction(Notification.Action.Builder(null, "Stop", pi(ACTION_STOP, 2)).build())
            .build()
    }
}
