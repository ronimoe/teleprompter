package com.telepromter.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Listens for button presses from Bluetooth clickers / camera remotes while the camera app is
 * in front, and forwards them to the prompter strip. Only external (Bluetooth/USB) devices are
 * handled; the phone's own volume buttons always behave normally.
 */
class ClickerService : AccessibilityService() {

    companion object {
        /** Keys that shutter remotes, page turners and media clickers commonly send. */
        val CLICKER_KEYS = setOf(
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_CAMERA,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
        )

        /** Last button seen, for the "test your clicker" line on the main screen. */
        @Volatile var lastKeyDescription: String? = null
        var lastKeyListener: ((String) -> Unit)? = null

        fun isEnabled(ctx: Context): Boolean {
            val enabled = Settings.Secure.getString(
                ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val me = ComponentName(ctx, ClickerService::class.java)
            val names = setOf(me.flattenToString(), me.flattenToShortString())
            return enabled.split(':').any { entry -> names.any { it.equals(entry, ignoreCase = true) } }
        }
    }

    private val interpreter = ClickInterpreter()
    /** Key codes whose ACTION_DOWN we consumed, so the matching ACTION_UP is consumed too. */
    private val consumedKeys = mutableSetOf<Int>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        // Make sure key filtering is requested even if the XML flag was not applied.
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        when (event.action) {
            KeyEvent.ACTION_UP -> return consumedKeys.remove(code)
            KeyEvent.ACTION_DOWN -> if (event.repeatCount > 0) return code in consumedKeys
            else -> return false
        }

        val device = event.device ?: InputDevice.getDevice(event.deviceId)
        val external = device?.isExternal == true
        report(code, device, external)

        if (!external || code !in CLICKER_KEYS) return false
        val overlay = OverlayService.instance ?: return false
        if (!overlay.isStripVisible()) return false

        val syncCamera = PrompterSettings.load(this).clickerSyncCamera
        when (interpreter.onPress(event.eventTime, syncCamera)) {
            ClickInterpreter.Action.TOGGLE -> overlay.clickerToggle()
            ClickInterpreter.Action.UNDO_AND_REWIND -> overlay.clickerUndoAndRewind()
            ClickInterpreter.Action.SYNC_RECORDING -> overlay.clickerSyncRecording()
            ClickInterpreter.Action.IGNORE -> {}
        }

        // "Sync with camera" mode lets the press through so the camera starts/stops recording.
        if (syncCamera) return false
        consumedKeys += code
        return true
    }

    private fun report(code: Int, device: InputDevice?, external: Boolean) {
        val key = KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
        val desc = if (external) "$key from \"${device?.name ?: "Bluetooth device"}\""
        else "$key from the phone's own buttons (ignored)"
        lastKeyDescription = desc
        lastKeyListener?.invoke(desc)
    }
}

/**
 * Turns raw key-downs into clicker actions.
 *  - Presses within [burstMs] are one press (some remotes send two key codes per click).
 *  - Prompter mode: a press toggles play/pause immediately; a second press within [doubleMs]
 *    undoes that toggle and jumps back two lines.
 *  - Sync-camera mode: every press means "recording started/stopped".
 */
class ClickInterpreter(private val burstMs: Long = 120, private val doubleMs: Long = 400) {
    enum class Action { TOGGLE, UNDO_AND_REWIND, SYNC_RECORDING, IGNORE }

    private var lastKeyAt = Long.MIN_VALUE / 2
    private var lastPressAt = Long.MIN_VALUE / 2

    fun onPress(timeMs: Long, syncCamera: Boolean): Action {
        val burst = timeMs - lastKeyAt < burstMs
        lastKeyAt = timeMs
        if (burst) return Action.IGNORE
        if (syncCamera) return Action.SYNC_RECORDING
        return if (timeMs - lastPressAt < doubleMs) {
            lastPressAt = Long.MIN_VALUE / 2
            Action.UNDO_AND_REWIND
        } else {
            lastPressAt = timeMs
            Action.TOGGLE
        }
    }
}
