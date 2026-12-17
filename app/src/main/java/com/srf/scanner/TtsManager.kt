package com.srf.scanner

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class TtsManager(context: Context) : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = TextToSpeech(context, this)
    private var ready = false

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("id", "ID")
            tts?.setSpeechRate(1.1f)
            ready = true
        }
    }

    fun speakCourierOnly(courierRaw: String) {
        val text = mapCourierPhonetic(courierRaw)
        if (text.isNotEmpty()) speak(text)
    }

    fun speak(text: String) {
        if (!ready || text.isBlank()) return
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "srf_tts")
    }

    fun mapCourierPhonetic(raw: String): String {
        val u = raw.uppercase(Locale.ROOT)
        return when {
            u.contains("J&T") || u.contains("JNT") -> "je en te"
            u.contains("JNE") -> "je en"
            u.contains("SPX") || u.contains("SHOPEE") -> "es pe eks"
            u.contains("LEX") || u.contains("LAZADA") -> "leks"
            u.contains("SICEPAT") -> "si cepat"
            u.contains("ANTERAJA") -> "anter aja"
            u.contains("ID") -> "ai di ekspres"
            else -> u.lowercase(Locale.ROOT)
        }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
    }
}
