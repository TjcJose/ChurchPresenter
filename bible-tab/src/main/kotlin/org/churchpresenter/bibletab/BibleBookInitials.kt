package org.churchpresenter.bibletab

import net.sourceforge.pinyin4j.PinyinHelper

/**
 * Algorithmic book initials for the search box's quick locate — no config file, nothing to set up.
 *
 * The operator types the initials of a book (and a chapter) to jump to it: "csj 1" lands on 创世记
 * chapter 1, "sos" on Song of Solomon, "1c 3" on 1 Corinthians 3. The initials are derived from the
 * book's own name, whatever language the loaded Bible is in — an English/Latin name yields the first
 * letter of each word, and a Chinese one the pinyin initial of each character.
 *
 * A single-letter Latin initial ("g" for Genesis, "j" for John) is deliberately not used: it would
 * match a dozen books, and the name-prefix matching already covers those. Only multi-character
 * initials (a Chinese name, a multi-word English name, a numbered book like "1 Samuel") are worth
 * matching, so callers should ignore a result shorter than two characters.
 */
internal object BibleBookInitials {

    /** "创世记" -> "csj"; "Song of Solomon" -> "sos"; "1 Samuel" -> "1s"; "Genesis" -> "g". */
    fun of(bookName: String): String {
        val sb = StringBuilder()
        var atWordStart = true
        for (ch in bookName.lowercase()) {
            when {
                ch == ' ' || ch == '-' || ch == '\'' || ch == '\u00A0' || ch == '’' -> atWordStart = true
                ch.isDigit() -> {
                    if (atWordStart) sb.append(ch)
                    atWordStart = false
                }
                ch in 'a'..'z' -> {
                    if (atWordStart) sb.append(ch)
                    atWordStart = false
                }
                isHan(ch) -> {
                    pinyinInitial(ch)?.let { sb.append(it) }
                    atWordStart = false
                }
            }
        }
        return sb.toString()
    }

    /** The pinyin initial of a Han character, or null when the library has no reading for it. */
    private fun pinyinInitial(ch: Char): Char? {
        val pinyin = PinyinHelper.toHanyuPinyinStringArray(ch)?.firstOrNull() ?: return null
        return pinyin.firstOrNull { it in 'a'..'z' }
    }

    private fun isHan(ch: Char): Boolean =
        Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN
}
