// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.utils

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.Locale

/**
 *  Fork addition: rules that make auto-correction less intrusive.
 *  1. A typed word that is in a dictionary is never auto-corrected (see [neverCorrectValidWords]).
 *  2. A typed word whose auto-correction was rejected by the user is never auto-corrected again.
 *     Rejection is either reverting the correction with backspace, or deleting the corrected word
 *     and typing the same thing again right away.
 *     Picking a different suggestion for such a word from the suggestion strip allows correction again.
 */
object RejectedCorrections {
    private const val PREF_REJECTED = "fork_rejected_corrections"
    private const val RETYPE_WINDOW_MS = 120_000L
    private const val MAX_WORDS = 5000

    /** when true, a typed word that is found in a dictionary (other than typing history) is never auto-corrected */
    @JvmField @Volatile var neverCorrectValidWords = true

    private val words = HashSet<String>()
    private var prefs: SharedPreferences? = null

    // most recent auto-correction, used for detecting "deleted the correction and typed the same again"
    private var lastCorrectedTyped: String? = null
    private var lastCorrectionTime = 0L
    private var backspacedSinceCorrection = false

    @JvmStatic @Synchronized fun init(context: Context) {
        if (prefs != null) return
        val p = try { context.prefs() } catch (_: Exception) { return }
        prefs = p
        words.addAll(p.getStringSet(PREF_REJECTED, emptySet()) ?: emptySet())
    }

    /** forget everything, for tests */
    @JvmStatic @Synchronized fun reset() {
        words.clear()
        prefs?.edit { remove(PREF_REJECTED) }
        lastCorrectedTyped = null
        backspacedSinceCorrection = false
    }

    /** @return whether [typedWord] must not be auto-corrected */
    @JvmStatic @Synchronized fun isRejected(typedWord: String): Boolean {
        if (typedWord.isEmpty()) return false
        val key = key(typedWord)
        return key in words || isRetypedAfterCorrection(key)
    }

    /** the user reverted the auto-correction of [typedWord] */
    @JvmStatic @Synchronized fun reject(typedWord: String) {
        if (typedWord.isEmpty()) return
        lastCorrectedTyped = null
        if (words.size >= MAX_WORDS) return
        if (words.add(key(typedWord))) save()
    }

    /** the user picked a different suggestion for [typedWord], so it may be corrected again */
    @JvmStatic @Synchronized fun allowAgain(typedWord: String) {
        lastCorrectedTyped = null
        if (typedWord.isNotEmpty() && words.remove(key(typedWord))) save()
    }

    /** [typedWord] was just replaced by an auto-correction */
    @JvmStatic @Synchronized fun onAutoCorrected(typedWord: String) {
        lastCorrectedTyped = key(typedWord)
        lastCorrectionTime = System.currentTimeMillis()
        backspacedSinceCorrection = false
    }

    @JvmStatic @Synchronized fun onBackspace() {
        if (lastCorrectedTyped != null) backspacedSinceCorrection = true
    }

    /** [typedWord] was committed as typed (no auto-correction happened) */
    @JvmStatic @Synchronized fun onTypedWordCommitted(typedWord: String) {
        val key = key(typedWord)
        val retyped = isRetypedAfterCorrection(key)
        lastCorrectedTyped = null
        if (retyped && words.size < MAX_WORDS && words.add(key)) save()
    }

    private fun isRetypedAfterCorrection(key: String) = backspacedSinceCorrection && key == lastCorrectedTyped
        && System.currentTimeMillis() - lastCorrectionTime < RETYPE_WINDOW_MS

    private fun save() {
        prefs?.edit { putStringSet(PREF_REJECTED, HashSet(words)) }
    }

    // case-insensitive key that also works for Turkish dotted / dotless i, no matter the current locale
    private fun key(word: String) = word.lowercase(Locale.ROOT).replace("\u0307", "").replace('ı', 'i')
}
