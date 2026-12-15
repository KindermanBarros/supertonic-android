package com.brahmadeo.supertonic.tts.orpheus

object OrpheusNative {
    val available: Boolean = runCatching { System.loadLibrary("aborgue_orpheus") }.isSuccess
    external fun generate(path: String, prompt: String, maxTokens: Int): IntArray
    external fun cancel()
}
