package com.telepromter.app

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan

/**
 * Turns the raw script into styled text for the prompter.
 *  - **word**  → bold, accent colour (emphasis)
 *  - [PAUSE]   → small "— pause —" marker; scrolling stops when it reaches the reading line
 */
object ScriptFormatter {
    const val ACCENT = 0xFFFFC94D.toInt()
    private val TOKEN = Regex("""\*\*(.+?)\*\*|\[pause]""", RegexOption.IGNORE_CASE)
    private val WORD = Regex("""\S+""")

    class Result(val text: CharSequence, val pauseOffsets: List<Int>, val wordCount: Int)

    fun format(raw: String): Result {
        val out = SpannableStringBuilder()
        val pauses = mutableListOf<Int>()
        val plain = StringBuilder() // text without markers, for the word count
        var last = 0
        for (m in TOKEN.findAll(raw)) {
            val before = raw.substring(last, m.range.first)
            out.append(before); plain.append(before)
            val bold = m.groups[1]?.value
            val start = out.length
            if (bold != null) {
                out.append(bold); plain.append(bold)
                out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(ForegroundColorSpan(ACCENT), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else {
                pauses += start
                out.append("— pause —")
                out.setSpan(ForegroundColorSpan(ACCENT), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(RelativeSizeSpan(0.7f), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            last = m.range.last + 1
        }
        val tail = raw.substring(last)
        out.append(tail); plain.append(tail)
        shrinkBlankLines(out)
        return Result(out, pauses, WORD.findAll(plain).count())
    }

    /**
     * Blank lines between paragraphs become short gaps, so an empty line never sits
     * on the reading line while the next sentence is still dimmed below it.
     */
    private fun shrinkBlankLines(out: SpannableStringBuilder) {
        for (i in 1 until out.length) {
            if (out[i] == '\n' && out[i - 1] == '\n') {
                out.setSpan(RelativeSizeSpan(0.35f), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    /** "1:05" style duration for [words] at [wpm]. */
    fun duration(words: Int, wpm: Int): String {
        val secs = (words * 60f / wpm.coerceAtLeast(1)).toInt()
        return "%d:%02d".format(secs / 60, secs % 60)
    }
}
