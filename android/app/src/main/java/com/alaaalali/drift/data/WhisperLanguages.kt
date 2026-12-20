package com.alaaalali.drift.data

import androidx.annotation.StringRes
import com.alaaalali.drift.R
import java.util.Locale

data class WhisperLanguage(val code: String, @StringRes val nameRes: Int)

/**
 * Language codes offered for transcription. The stored value is the ISO code;
 * "" asks whisper to detect the language itself.
 */
object WhisperLanguages {
    const val AUTO = ""

    val all = listOf(
        WhisperLanguage(AUTO, R.string.lang_auto),
        WhisperLanguage("de", R.string.lang_de),
        WhisperLanguage("en", R.string.lang_en),
        WhisperLanguage("es", R.string.lang_es),
        WhisperLanguage("fr", R.string.lang_fr),
        WhisperLanguage("it", R.string.lang_it),
        WhisperLanguage("pt", R.string.lang_pt),
        WhisperLanguage("nl", R.string.lang_nl),
        WhisperLanguage("pl", R.string.lang_pl),
        WhisperLanguage("tr", R.string.lang_tr),
        WhisperLanguage("ru", R.string.lang_ru),
        WhisperLanguage("uk", R.string.lang_uk),
        WhisperLanguage("ar", R.string.lang_ar),
        WhisperLanguage("hi", R.string.lang_hi),
        WhisperLanguage("zh", R.string.lang_zh),
        WhisperLanguage("ja", R.string.lang_ja),
    )

    /** Phone language mapped to an offered code; unsupported languages fall back to English. */
    fun systemDefault(locale: Locale = Locale.getDefault()): String {
        val language = locale.language.lowercase(Locale.US)
        return all.firstOrNull { it.code.isNotEmpty() && it.code == language }?.code ?: "en"
    }

    /** Stored value to effective code: nothing stored follows the phone, "" means auto-detect. */
    fun normalize(stored: String?, locale: Locale = Locale.getDefault()): String =
        stored ?: systemDefault(locale)

    @StringRes
    fun nameRes(code: String): Int? = all.firstOrNull { it.code == code }?.nameRes
}
