package com.srf.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var settings: SettingsManager
    private lateinit var tts: TtsManager
    private lateinit var previewView: PreviewView
    private lateinit var tvMarketplaceBanner: TextView
    private lateinit var tvStatusPill: TextView
    private lateinit var btnSync: Button
    private lateinit var scannerContainer: View
    private lateinit var settingsContainer: View

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var lastScanCode = ""
    private var lastScanTime = 0L
    private val queuePrefs by lazy { getSharedPreferences("srf_queue_db", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settings = SettingsManager(this)
        tts = TtsManager(this)

        previewView = findViewById(R.id.previewView)
        tvMarketplaceBanner = findViewById(R.id.tvMarketplaceBanner)
        tvStatusPill = findViewById(R.id.tvStatusPill)
        btnSync = findViewById(R.id.btnSync)
        scannerContainer = findViewById(R.id.scannerContainer)
        settingsContainer = findViewById(R.id.settingsContainer)

        val cbShopee = findViewById<CheckBox>(R.id.cbShopee)
        val cbTiktok = findViewById<CheckBox>(R.id.cbTiktok)
        val cbLazada = findViewById<CheckBox>(R.id.cbLazada)
        val etAppUrl = findViewById<EditText>(R.id.etAppUrl)
        val etDeviceName = findViewById<EditText>(R.id.etDeviceName)

        cbShopee.isChecked = settings.allowShopee
        cbTiktok.isChecked = settings.allowTiktok
        cbLazada.isChecked = settings.allowLazada
        etAppUrl.setText(settings.appUrl)
        etDeviceName.setText(settings.deviceName)

        updateMarketplaceBanner()

        findViewById<Button>(R.id.navKirim).setOnClickListener {
            scannerContainer.visibility = View.VISIBLE
            settingsContainer.visibility = View.GONE
        }

        findViewById<Button>(R.id.navSettings).setOnClickListener {
            scannerContainer.visibility = View.GONE
            settingsContainer.visibility = View.VISIBLE
        }

        findViewById<Button>(R.id.btnSaveSettings).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Konfirmasi Perubahan")
                .setMessage("Terapkan filter marketplace dan pengaturan baru?")
                .setPositiveButton("YA, SIMPAN") { _, _ ->
                    settings.allowShopee = cbShopee.isChecked
                    settings.allowTiktok = cbTiktok.isChecked
                    settings.allowLazada = cbLazada.isChecked
                    settings.appUrl = etAppUrl.text.toString()
                    settings.deviceName = etDeviceName.text.toString()
                    updateMarketplaceBanner()
                    Toast.makeText(this, "Pengaturan disimpan", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("BATAL", null)
                .show()
        }

        findViewById<Button>(R.id.btnTestVoice).setOnClickListener {
            tts.speakCourierOnly("J&T")
        }

        findViewById<Button>(R.id.btnManualTest).setOnClickListener {
            val input = EditText(this)
            input.hint = "Contoh: SPX123456 atau JP987654"
            AlertDialog.Builder(this)
                .setTitle("Input Resi Manual")
                .setView(input)
                .setPositiveButton("SCAN") { _, _ ->
                    val code = input.text.toString().trim()
                    if (code.isNotEmpty()) handleScannedResi(code)
                }
                .setNegativeButton("BATAL", null)
                .show()
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 101)
        }
    }

    private fun updateMarketplaceBanner() {
        tvMarketplaceBanner.text = settings.getActiveMarketplaceLabel()
        val anyOn = settings.allowShopee || settings.allowTiktok || settings.allowLazada
        if (anyOn) {
            tvMarketplaceBanner.setBackgroundColor(Color.WHITE)
            tvMarketplaceBanner.setTextColor(Color.parseColor("#163788"))
        } else {
            tvMarketplaceBanner.setBackgroundColor(Color.parseColor("#FEF2F2"))
            tvMarketplaceBanner.setTextColor(Color.parseColor("#B91C1C"))
        }
    }

    private fun detectMarketplace(resi: String): String {
        val u = resi.uppercase()
        return when {
            u.startsWith("SPX") -> "SHOPEE"
            u.startsWith("LEX") || u.startsWith("LXAD") -> "LAZADA"
            u.startsWith("TT") -> "TIKTOK"
            else -> "SHOPEE"
        }
    }

    private fun detectCourier(resi: String): String {
        val u = resi.uppercase()
        return when {
            u.startsWith("JP") || u.startsWith("JT") -> "J&T"
            u.startsWith("JNE") -> "JNE"
            u.startsWith("SPX") -> "SPX"
            u.startsWith("LEX") || u.startsWith("LXAD") -> "LEX"
            else -> "J&T"
        }
    }

    private fun handleScannedResi(raw: String) {
        val resi = raw.trim().uppercase()
        val now = System.currentTimeMillis()
        if (resi == lastScanCode && now - lastScanTime < 2000) return
        lastScanCode = resi
        lastScanTime = now

        val mp = detectMarketplace(resi)
        if (!settings.isMarketplaceAllowed(mp)) {
            tvStatusPill.text = "Ditolak Filter ($mp): $resi"
            vibrate(250)
            tts.speak("Salah marketplace, resi ditolak")
            return
        }

        val courier = detectCourier(resi)
        tvStatusPill.text = "Berhasil: $resi ($courier)"
        vibrate(70)
        // Scan Kirim normal: cukup sebut ekspedisi saja tanpa ok/berhasil
        tts.speakCourierOnly(courier)

        val currentCount = queuePrefs.getInt("queue_count", 0) + 1
        queuePrefs.edit().putInt("queue_count", currentCount).apply()
        btnSync.text = "SYNC ($currentCount)"
    }

    private fun vibrate(ms: Long) {
        val v = getSystemService(VIBRATOR_SERVICE) as? Vibrator
        v?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val scanner = BarcodeScanning.getClient()
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                val mediaImage = imageProxy.image
                if (mediaImage != null) {
                    val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                    scanner.process(image)
                        .addOnSuccessListener { barcodes ->
                            for (b in barcodes) {
                                val raw = b.rawValue
                                if (!raw.isNullOrBlank()) {
                                    runOnUiThread { handleScannedResi(raw) }
                                    break
                                }
                            }
                        }
                        .addOnCompleteListener { imageProxy.close() }
                } else {
                    imageProxy.close()
                }
            }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (_: Exception) {}
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onDestroy() {
        super.onDestroy()
        tts.shutdown()
        cameraExecutor.shutdown()
    }
}
