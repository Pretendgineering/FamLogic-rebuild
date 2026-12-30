package org.famlogic.core.share

/**
 * What FamLogic takes from something shared to it from another app (IDEA-011, first slice: shared text and links).
 * What arrives is data from another app, so it is only ever put in front of the person as words to look over: it is
 * never followed, opened or sent anywhere until they have seen the preview and chosen to save.
 */
object ShareIntake {
    /** The longest words Quick add takes. */
    const val MAX = 300

    /** The words to offer to Quick add for a share, or null when this is not shared text. */
    fun text(action: String?, mimeType: String?, text: CharSequence?, subject: CharSequence?): String? {
        if (action != "android.intent.action.SEND") return null
        if (mimeType?.substringBefore(';')?.trim()?.lowercase() != "text/plain") return null
        val body = tidy(text)
        if (body.isEmpty()) return null
        val title = tidy(subject)
        // A page shared from a browser is a title in the subject and the address in the text: keep both.
        val words = if (title.isNotEmpty() && title != body && isAddress(body)) "$title $body" else body
        return words.take(MAX)
    }

    private fun isAddress(s: String) = (s.startsWith("https://") || s.startsWith("http://")) && s.none { it.isWhitespace() }

    private fun tidy(s: CharSequence?): String =
        (s?.toString() ?: "").filter { it == '\n' || it == '\t' || !it.isISOControl() }.replace(Regex("\\s+"), " ").trim()
}
