package chimahon.novel.audiobook

import chimahon.anki.LazyAnkiSentenceAudioProvider

data class AudiobookLookup(
    val word: String,
    val sentence: String,
    val sentenceOffset: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val audio: LazyAnkiSentenceAudioProvider?,
    val fromEpub: Boolean = false,
)
