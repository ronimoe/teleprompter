package com.telepromter.app

import android.view.InputDevice
import android.view.KeyEvent

/**
 * Bluetooth clicker / camera-remote handling. While the strip is open its window takes key focus
 * (see [OverlayService.updateKeyFocus]), so presses arrive here with no Accessibility service.
 * Only presses from external (Bluetooth/USB) devices control the strip; the phone's own buttons
 * fall through and work as normal.
 */
class ClickerKeys(private val overlay: OverlayService) {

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

        /** Updates the "Last button" line on the main screen. */
        fun report(code: Int, device: InputDevice?, external: Boolean) {
            val key = KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
            val desc = if (external) "$key from \"${device?.name ?: "Bluetooth device"}\""
            else "$key from the phone's own buttons (ignored)"
            lastKeyDescription = desc
            lastKeyListener?.invoke(desc)
        }
    }

    private val interpreter = ClickInterpreter()
    /** Key codes whose ACTION_DOWN we consumed, so the matching ACTION_UP is consumed too. */
    private val consumedKeys = mutableSetOf<Int>()

    /** Returns true when the press was used and must not go anywhere else. */
    fun onKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        when (event.action) {
            KeyEvent.ACTION_UP -> return consumedKeys.remove(code)
            KeyEvent.ACTION_DOWN -> if (event.repeatCount > 0) return code in consumedKeys
            else -> return false
        }

        val device = event.device ?: InputDevice.getDevice(event.deviceId)
        val external = device?.isExternal == true
        report(code, device, external)

        if (!external || code !in CLICKER_KEYS || !overlay.isStripVisible()) return false

        when (interpreter.onPress(event.eventTime)) {
            ClickInterpreter.Action.TOGGLE -> overlay.clickerToggle()
            ClickInterpreter.Action.UNDO_AND_REWIND -> overlay.clickerUndoAndRewind()
            ClickInterpreter.Action.IGNORE -> {}
        }
        consumedKeys += code
        return true
    }
}

/**
 * Turns raw key-downs into clicker actions.
 *  - Presses within [burstMs] are one press (some remotes send two key codes per click).
 *  - A press toggles play/pause immediately; a second press within [doubleMs] undoes that
 *    toggle and jumps back two lines.
 */
class ClickInterpreter(private val burstMs: Long = 120, private val doubleMs: Long = 400) {
    enum class Action { TOGGLE, UNDO_AND_REWIND, IGNORE }

    private var lastKeyAt = Long.MIN_VALUE / 2
    private var lastPressAt = Long.MIN_VALUE / 2

    fun onPress(timeMs: Long): Action {
        val burst = timeMs - lastKeyAt < burstMs
        lastKeyAt = timeMs
        if (burst) return Action.IGNORE
        return if (timeMs - lastPressAt < doubleMs) {
            lastPressAt = Long.MIN_VALUE / 2
            Action.UNDO_AND_REWIND
        } else {
            lastPressAt = timeMs
            Action.TOGGLE
        }
    }
}
