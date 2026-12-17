package com.srf.scanner

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlin.math.PI
import kotlin.math.sin

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var lastPickedCallbackType: String = "ok"

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val ringtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            val prefs = getSharedPreferences("srf_native_prefs", Context.MODE_PRIVATE)
            val uriStr = uri?.toString() ?: ""
            prefs.edit().putString("ringtone_$lastPickedCallbackType", uriStr).apply()
            val title = if (uri != null) {
                try {
                    RingtoneManager.getRingtone(this, uri)?.getTitle(this) ?: "Ringtone Terpilih"
                } catch (e: Exception) { "Ringtone Terpilih" }
            } else { "Default" }
            runOnUiThread {
                val safeTitle = title.replace("'", "\\'")
                webView.evaluateJavascript(
                    "if(window.onNativeRingtonePicked){window.onNativeRingtonePicked('$lastPickedCallbackType','$safeTitle');}",
                    null
                )
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        webView = WebView(this)
        setContentView(webView)

        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.cacheMode = WebSettings.LOAD_DEFAULT

        webView.addJavascriptInterface(NativeBridge(this), "SRFNative")
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                return false
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                runOnUiThread {
                    request?.grant(request.resources)
                }
            }
        }

        webView.loadUrl("file:///android_asset/index.html")
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (this::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    inner class NativeBridge(private val ctx: Context) {

        @JavascriptInterface
        fun playBeep(type: String, mode: String) {
            // mode: "pro" (Beep Scanner Profesional) | "ringtone" (Ringtone Bawaan HP)
            if (mode == "ringtone") {
                playSystemRingtone(type)
            } else {
                playProBeep(type)
            }
        }

        private fun playSystemRingtone(type: String) {
            try {
                val prefs = ctx.getSharedPreferences("srf_native_prefs", Context.MODE_PRIVATE)
                val savedUri = prefs.getString("ringtone_$type", "") ?: ""
                val uri: Uri = if (savedUri.isNotEmpty()) {
                    Uri.parse(savedUri)
                } else {
                    when (type) {
                        "batal", "error" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                        else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    }
                }
                val r = RingtoneManager.getRingtone(ctx, uri)
                r?.play()
            } catch (e: Exception) {
                playProBeep(type)
            }
        }

        private fun playProBeep(type: String) {
            Thread {
                try {
                    when (type) {
                        "ok" -> {
                            // Beep laser scanner gudang tajam (2800 Hz, 95ms)
                            generateTone(2800.0, 95, 0.85)
                        }
                        "multi" -> {
                            // Double-high-low tajam untuk Multi QTY > 1
                            generateTone(2600.0, 90, 0.9)
                            Thread.sleep(50)
                            generateTone(3200.0, 140, 0.95)
                        }
                        "batal" -> {
                            // Peringatan keras 3x beep rendah-tinggi
                            for (i in 0..2) {
                                generateTone(850.0, 160, 0.95)
                                Thread.sleep(60)
                            }
                        }
                        else -> {
                            // Duplikat / tidak ditemukan / nonaktif
                            generateTone(1100.0, 110, 0.8)
                            Thread.sleep(55)
                            generateTone(900.0, 130, 0.8)
                        }
                    }
                } catch (_: Exception) { }
            }.start()
        }

        private fun generateTone(freqHz: Double, durationMs: Int, volume: Double) {
            val sampleRate = 44100
            val numSamples = (durationMs * sampleRate) / 1000
            val samples = ShortArray(numSamples)
            for (i in 0 until numSamples) {
                // sedikit harmonik agar terdengar seperti buzzer scanner industri
                val angle = 2.0 * PI * i / (sampleRate / freqHz)
                val wave = sin(angle) * 0.75 + sin(angle * 2.0) * 0.25
                samples[i] = (wave * Short.MAX_VALUE * volume).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(samples.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(samples, 0, samples.size)
            track.play()
            Thread.sleep((durationMs + 25).toLong())
            track.release()
        }

        @JavascriptInterface
        fun pickRingtone(type: String) {
            lastPickedCallbackType = type
            runOnUiThread {
                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION or RingtoneManager.TYPE_RINGTONE or RingtoneManager.TYPE_ALARM)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Pilih Ringtone untuk: ${type.uppercase()}")
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                }
                ringtonePickerLauncher.launch(intent)
            }
        }

        @JavascriptInterface
        fun vibrate(ms: Long) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                    vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION")
                        v.vibrate(ms)
                    }
                }
            } catch (_: Exception) { }
        }
    }
}
