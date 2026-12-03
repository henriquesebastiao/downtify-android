package com.henriquesebastiao.downtify.core.data.lyrics

/** Thrown by [LyricsTranslator] implementations when translation cannot complete. */
class LyricsTranslationException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)
