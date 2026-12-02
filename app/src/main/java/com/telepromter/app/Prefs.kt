package com.telepromter.app

import android.content.Context

/** All user settings, stored in SharedPreferences. */
data class PrompterSettings(
    val script: String,
    val wpm: Int,
    val textSizeSp: Int,
    val visibleLines: Int,
    val widthPercent: Int,
    val opacityPercent: Int,
    val countdown: Boolean,
    val offsetX: Int,
    val offsetY: Int,
    /** true = clicker press also reaches the camera (starts/stops recording + scrolling together). */
    val clickerSyncCamera: Boolean,
) {
    companion object {
        const val MIN_WPM = 60
        const val MAX_WPM = 250

        private const val FILE = "prompter"

        val SAMPLE_SCRIPT = """
            Hi! This text sits right under your front camera, so your eyes stay on the lens while you read.

            Tap the text to pause or play. Drag it up or down to go back or skip ahead.

            Use **bold** to highlight words you want to stress.

            [PAUSE]

            A pause marker stops the scrolling until you tap again. Paste your own script in the app to begin.
        """.trimIndent()

        fun load(ctx: Context): PrompterSettings {
            val p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            return PrompterSettings(
                script = p.getString("script", null) ?: SAMPLE_SCRIPT,
                wpm = p.getInt("wpm", 140),
                textSizeSp = p.getInt("textSizeSp", 24),
                visibleLines = p.getInt("visibleLines", 3),
                widthPercent = p.getInt("widthPercent", 72),
                opacityPercent = p.getInt("opacityPercent", 60),
                countdown = p.getBoolean("countdown", true),
                offsetX = p.getInt("offsetX", 0),
                offsetY = p.getInt("offsetY", 0),
                clickerSyncCamera = p.getBoolean("clickerSyncCamera", false),
            )
        }

        fun edit(ctx: Context, block: android.content.SharedPreferences.Editor.() -> Unit) {
            ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().apply(block).apply()
        }
    }
}
