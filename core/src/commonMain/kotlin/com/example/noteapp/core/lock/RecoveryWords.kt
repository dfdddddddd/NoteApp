package com.example.noteapp.core.lock

import com.example.noteapp.core.common.piecesOf
import okio.ByteString.Companion.toByteString

/**
 * 128 random bits as twelve words, made the way Bitcoin wallets make them (BIP-39): eleven bits a
 * word, the last four of the 132 being a checksum, so that most mistakes in copying are noticed.
 */
object RecoveryWords {
    const val COUNT: Int = 12
    const val ENTROPY_BYTES: Int = 16

    enum class Language(private val text: String) {
        ENGLISH(BIP39_ENGLISH), CZECH(BIP39_CZECH);

        val words: List<String> by lazy { text.split(' ', '\n').filter { it.isNotEmpty() } }
        internal val places: Map<String, Int> by lazy { words.withIndex().associate { (place, word) -> word to place } }

        companion object {
            /** The list for the app's language, English where there is none. */
            fun of(tag: String): Language = if (tag.startsWith("cs")) CZECH else ENGLISH
        }
    }

    sealed interface Reading {
        class Good(val entropy: ByteArray) : Reading

        /** Not twelve words. */
        data class WrongCount(val count: Int) : Reading

        /** This one is in neither list. */
        data class UnknownWord(val word: String) : Reading

        /** Every word is one of ours, but not in this order or not together. */
        data object DoesNotAddUp : Reading
    }

    fun of(entropy: ByteArray, language: Language): List<String> {
        require(entropy.size == ENTROPY_BYTES)
        val bits = entropy + checksum(entropy)
        return List(COUNT) { index ->
            var place = 0
            for (bit in index * WORD_BITS until (index + 1) * WORD_BITS) {
                place = place shl 1 or (bits[bit / 8].toInt() shr (7 - bit % 8) and 1)
            }
            language.words[place]
        }
    }

    /** Reads a code as somebody typed or pasted it: any spacing, capitals, numbers before the words. */
    fun read(text: String): Reading {
        val words = split(text)
        if (words.size != COUNT) return Reading.WrongCount(words.size)
        // The two lists have no word in common, so the words themselves say which one it is.
        val language = Language.entries.maxBy { list -> words.count { it in list.places } }
        val bits = ByteArray(ENTROPY_BYTES + 1)
        words.forEachIndexed { index, word ->
            val place = language.places[word] ?: return Reading.UnknownWord(word)
            for (bit in 0 until WORD_BITS) if (place shr (WORD_BITS - 1 - bit) and 1 == 1) {
                val at = index * WORD_BITS + bit
                bits[at / 8] = (bits[at / 8].toInt() or (1 shl (7 - at % 8))).toByte()
            }
        }
        val entropy = bits.copyOf(ENTROPY_BYTES)
        return if (bits.last() == checksum(entropy)) Reading.Good(entropy) else Reading.DoesNotAddUp
    }

    fun split(text: String): List<String> = text.lowercase().piecesOf { it.isLetter() }

    /** Four bits, at the top of a byte. */
    private fun checksum(entropy: ByteArray): Byte = (entropy.toByteString().sha256()[0].toInt() and 0xF0).toByte()

    private const val WORD_BITS = 11
}
