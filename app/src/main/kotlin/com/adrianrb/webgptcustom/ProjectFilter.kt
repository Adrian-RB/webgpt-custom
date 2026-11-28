package com.adrianrb.webgptcustom

import java.text.Normalizer
import java.util.Locale

sealed class ProjectFilter {
    object Open : ProjectFilter()
    object Damaged : ProjectFilter()
    data class Locked(val words: List<String>) : ProjectFilter() {
        fun matchesProject(name: String): Boolean {
            val normalized=normalize(name)
            return words.any { word ->
                normalized.startsWith(word) &&
                    (normalized.length==word.length || !continuation(normalized.codePointAt(word.length)))
            }
        }
    }
    companion object {
        fun normalize(value:String):String = Normalizer.normalize(value,Normalizer.Form.NFKC)
            .trim { it.isWhitespace() || Character.isSpaceChar(it) }
            .lowercase(Locale.ROOT)
        private fun continuation(cp:Int):Boolean = Character.isLetterOrDigit(cp) ||
            Character.getType(cp) in listOf(
                Character.NON_SPACING_MARK.toInt(),
                Character.COMBINING_SPACING_MARK.toInt(),
                Character.ENCLOSING_MARK.toInt()
            )
        private fun validWord(word:String):Boolean {
            if(word.isEmpty() || word.length>80 || !Character.isLetterOrDigit(word.codePointAt(0))) return false
            var i=0
            while(i<word.length) {
                val cp=word.codePointAt(i)
                if(!continuation(cp)) return false
                i+=Character.charCount(cp)
            }
            return true
        }
        fun validate(raw:List<String>):Locked? {
            val words=raw.map(::normalize)
            if(words.isEmpty() || words.size>64 || words.distinct().size!=words.size ||
                words.any { !validWord(it) }) return null
            return Locked(words.toList())
        }
    }
}
