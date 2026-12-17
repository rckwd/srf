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
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var settings: SettingsManager
    private lateinit var tts: TtsManager
    private lateinit var previewView: PreviewView
    private lateinit var tvHeaderTitle: TextView
    private lateinit var tvMarketplaceBanner: TextView
    private lateinit var tvStatusPill: TextView
    private lateinit var tvResultTitle: TextView
    private lateinit var tvResultSub: TextView
    private lateinit var tvStat1: TextView
    private lateinit var tvStat2: TextView
    private lateinit var tvStat3: TextView
    private lateinit var tvDashSummary: TextView
    private lateinit var tvDashRecent: TextView
    private lateinit var btnSync: Button
    private lateinit var btnFlash: Button
    private lateinit var btnCamToggle: Button
    private lateinit var btnActionQueue: Button
    private lateinit var navDashboard: Button
    private lateinit var navKirim: Button
    private lateinit var navRetur: Button
    private lateinit var navSettings: Button
    private lateinit var scannerContainer: View
    private lateinit var dashboardContainer: View
    private lateinit var settingsContainer: View

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val netExecutor = Executors.newSingleThreadExecutor()
    private var camera: Camera? = null
    private var flashOn = false
    private var cameraEnabled = true
    private var currentMode = "KIRIM"
    private var lastScanCode = ""
    private var lastScanTime = 0L
    private val queuePrefs by lazy { getSharedPreferences("srf_queue_db", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settings = SettingsManager(this)
        tts = TtsManager(this)

        previewView = findViewById(R.id.previewView)
        tvHeaderTitle = findViewById(R.id.tvHeaderTitle)
        tvMarketplaceBanner = findViewById(R.id.tvMarketplaceBanner)
        tvStatusPill = findViewById(R.id.tvStatusPill)
        tvResultTitle = findViewById(R.id.tvResultTitle)
        tvResultSub = findViewById(R.id.tvResultSub)
        tvStat1 = findViewById(R.id.tvStat1)
        tvStat2 = findViewById(R.id.tvStat2)
        tvStat3 = findViewById(R.id.tvStat3)
        tvDashSummary = findViewById(R.id.tvDashSummary)
        tvDashRecent = findViewById(R.id.tvDashRecent)
        btnSync = findViewById(R.id.btnSync)
        btnFlash = findViewById(R.id.btnFlash)
        btnCamToggle = findViewById(R.id.btnCamToggle)
        btnActionQueue = findViewById(R.id.btnActionQueue)
        navDashboard = findViewById(R.id.navDashboard)
        navKirim = findViewById(R.id.navKirim)
        navRetur = findViewById(R.id.navRetur)
        navSettings = findViewById(R.id.navSettings)
        scannerContainer = findViewById(R.id.scannerContainer)
        dashboardContainer = findViewById(R.id.dashboardContainer)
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
        refreshCounters()

        navDashboard.setOnClickListener { switchTab("DASHBOARD") }
        navKirim.setOnClickListener { switchTab("KIRIM") }
        navRetur.setOnClickListener { switchTab("RETUR") }
        navSettings.setOnClickListener { switchTab("SETTINGS") }

        btnFlash.setOnClickListener {
            flashOn = !flashOn
            camera?.cameraControl?.enableTorch(flashOn)
            btnFlash.text = if (flashOn) "FLASH ON" else "FLASH"
        }

        btnCamToggle.setOnClickListener {
            cameraEnabled = !cameraEnabled
            btnCamToggle.text = if (cameraEnabled) "KAMERA ON" else "KAMERA OFF"
            btnCamToggle.setBackgroundColor(Color.parseColor(if (cameraEnabled) "#16A34A" else "#64748B"))
        }

        findViewById<Button>(R.id.btnActionPull).setOnClickListener { syncQueueToEndpoint() }
        btnSync.setOnClickListener { syncQueueToEndpoint() }

        findViewById<Button>(R.id.btnActionClear).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Hapus Antrean?")
                .setMessage("Semua resi yang belum disinkronkan akan dihapus dari HP.")
                .setPositiveButton("HAPUS") { _, _ ->
                    queuePrefs.edit().putString("pending_items", "[]").apply()
                    refreshCounters()
                    Toast.makeText(this, "Antrean dibersihkan", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("BATAL", null)
                .show()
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
            input.hint = "Ketik / tempel nomor resi asli"
            AlertDialog.Builder(this)
                .setTitle("Input Resi Manual")
                .setView(input)
                .setPositiveButton("PROSES") { _, _ ->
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

    private fun switchTab(tab: String) {
        val activeBg = Color.parseColor("#EFF6FF")
        val activeTxt = Color.parseColor("#163788")
        val idleBg = Color.parseColor("#FFFFFF")
        val idleTxt = Color.parseColor("#64748B")

        listOf(navDashboard, navKirim, navRetur, navSettings).forEach {
            it.setBackgroundColor(idleBg)
            it.setTextColor(idleTxt)
        }

        when (tab) {
            "DASHBOARD" -> {
                navDashboard.setBackgroundColor(activeBg)
                navDashboard.setTextColor(activeTxt)
                tvHeaderTitle.text = "SRF V4 • DASHBOARD"
                dashboardContainer.visibility = View.VISIBLE
                scannerContainer.visibility = View.GONE
                settingsContainer.visibility = View.GONE
                refreshCounters()
            }
            "KIRIM" -> {
                currentMode = "KIRIM"
                navKirim.setBackgroundColor(activeBg)
                navKirim.setTextColor(activeTxt)
                tvHeaderTitle.text = "SRF V4 • SCAN KIRIM"
                tvStatusPill.text = "●  Arahkan kamera ke barcode resi"
                scannerContainer.visibility = View.VISIBLE
                dashboardContainer.visibility = View.GONE
                settingsContainer.visibility = View.GONE
            }
            "RETUR" -> {
                currentMode = "RETUR"
                navRetur.setBackgroundColor(activeBg)
                navRetur.setTextColor(activeTxt)
                tvHeaderTitle.text = "SRF V4 • SCAN RETUR"
                tvStatusPill.text = "●  Arahkan kamera ke barcode retur"
                scannerContainer.visibility = View.VISIBLE
                dashboardContainer.visibility = View.GONE
                settingsContainer.visibility = View.GONE
            }
            "SETTINGS" -> {
                navSettings.setBackgroundColor(activeBg)
                navSettings.setTextColor(activeTxt)
                tvHeaderTitle.text = "SRF V4 • PENGATURAN"
                settingsContainer.visibility = View.VISIBLE
                scannerContainer.visibility = View.GONE
                dashboardContainer.visibility = View.GONE
            }
        }
    }

    private fun refreshCounters() {
        val arr = JSONArray(queuePrefs.getString("pending_items", "[]") ?: "[]")
        val n = arr.length()
        btnSync.text = "SYNC ($n)"
        btnActionQueue.text = "ANTREAN: $n"
        tvStat3.text = "Antrean: $n"
        tvDashSummary.text = "Total antrean menunggu sinkronisasi: $n resi"
        if (n > 0) {
            val sb = StringBuilder()
            val limit = minOf(n, 10)
            for (i in n - 1 downTo n - limit) {
                val o = arr.getJSONObject(i)
                sb.append("• ").append(o.optString("resi"))
                    .append(" (").append(o.optString("marketplace"))
                    .append(" / ").append(o.optString("mode", "KIRIM"))
                    .append(")\n")
            }
            tvDashRecent.text = sb.toString().trim()
        } else {
            tvDashRecent.text = "Belum ada antrean scan lokal."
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
            u.startsWith("TT") || u.startsWith("ZX") || u.startsWith("JY") -> "TIKTOK"
            else -> "SHOPEE"
        }
    }

    private fun detectCourier(resi: String): String {
        val u = resi.uppercase()
        return when {
            u.startsWith("JP") || u.startsWith("JT") || u.startsWith("JY") -> "J&T"
            u.startsWith("JNE") -> "JNE"
            u.startsWith("SPX") -> "SPX"
            u.startsWith("LEX") || u.startsWith("LXAD") -> "LEX"
            u.startsWith("ID") -> "ID"
            else -> "J&T"
        }
    }

    private fun handleScannedResi(raw: String) {
        if (!cameraEnabled) return
        val resi = raw.trim().uppercase()
        if (resi.length < 5) return
        val now = System.currentTimeMillis()
        if (resi == lastScanCode && now - lastScanTime < 2200) return
        lastScanCode = resi
        lastScanTime = now

        val mp = detectMarketplace(resi)
        if (currentMode == "KIRIM" && !settings.isMarketplaceAllowed(mp)) {
            tvStatusPill.text = "●  Ditolak Filter ($mp): $resi"
            tvResultTitle.text = "DITOLAK: $resi ($mp)"
            tvResultTitle.setTextColor(Color.parseColor("#DC2626"))
            tvResultSub.text = "Filter marketplace $mp sedang nonaktif"
            vibrate(250)
            tts.speak("Salah marketplace, resi ditolak")
            return
        }

        val courier = detectCourier(resi)
        val arr = JSONArray(queuePrefs.getString("pending_items", "[]") ?: "[]")
        val obj = JSONObject().apply {
            put("resi", resi)
            put("marketplace", mp)
            put("courier", courier)
            put("mode", currentMode)
            put("device", settings.deviceName)
            put("timestamp", now)
        }
        arr.put(obj)
        queuePrefs.edit().putString("pending_items", arr.toString()).apply()
        refreshCounters()

        tvStatusPill.text = "●  Tercatat: $resi"
        tvResultTitle.text = "TERCATAT: $resi • $mp"
        tvResultTitle.setTextColor(Color.parseColor("#0F172A"))
        tvResultSub.text = "Mode: $currentMode  |  Ekspedisi: $courier  |  Masuk antrean lokal"
        vibrate(70)
        tts.speakCourierOnly(courier)
    }

    private fun syncQueueToEndpoint() {
        val targetUrl = settings.appUrl.trim()
        val rawArr = queuePrefs.getString("pending_items", "[]") ?: "[]"
        val arr = JSONArray(rawArr)
        if (arr.length() == 0) {
            Toast.makeText(this, "Tidak ada antrean untuk disinkronkan", Toast.LENGTH_SHORT).show()
            return
        }
        if (targetUrl.isEmpty()) {
            Toast.makeText(this, "Isi APP URL (/exec) di Pengaturan dulu", Toast.LENGTH_SHORT).show()
            return
        }

        btnSync.isEnabled = false
        btnSync.text = "SYNC..."

        netExecutor.execute {
            var ok = false
            try {
                val url = URL(targetUrl)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }
                val payload = JSONObject().apply {
                    put("action", "scan_kirim_batch")
                    put("device", settings.deviceName)
                    put("items", arr)
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }
                val code = conn.responseCode
                conn.disconnect()
                ok = code in 200..299
            } catch (_: Exception) {
                ok = false
            }

            runOnUiThread {
                btnSync.isEnabled = true
                if (ok) {
                    queuePrefs.edit().putString("pending_items", "[]").apply()
                    refreshCounters()
                    Toast.makeText(this, "Sinkronisasi berhasil", Toast.LENGTH_SHORT).show()
                } else {
                    refreshCounters()
                    Toast.makeText(this, "Gagal kirim ke endpoint, antrean tetap disimpan", Toast.LENGTH_SHORT).show()
                }
            }
        }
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
                if (mediaImage != null && cameraEnabled) {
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
                camera = cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (_: Exception) {}
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onDestroy() {
        super.onDestroy()
        tts.shutdown()
        cameraExecutor.shutdown()
        netExecutor.shutdown()
    }
}
