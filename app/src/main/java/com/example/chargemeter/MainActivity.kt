package com.example.chargemeter

import android.app.Activity
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import kotlin.math.abs

class MainActivity : Activity() {

    // Chạm vào số W để đổi hệ số x1 / x2.
    // Một số máy Oppo (SuperVOOC, pin 2 cell) chỉ báo dòng của 1 cell -> dùng x2.
    private var multiplier = 1.0

    private lateinit var tvWatt: TextView
    private lateinit var tvTemp: TextView
    private lateinit var tvDetail: TextView
    private val handler = Handler(Looper.getMainLooper())

    private val ticker = object : Runnable {
        override fun run() {
            update()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#101418"))
            setPadding(48, 48, 48, 48)
        }
        tvWatt = TextView(this).apply {
            textSize = 64f
            setTextColor(Color.parseColor("#4ADE80"))
            gravity = Gravity.CENTER
            text = "-- W"
            setOnClickListener { multiplier = if (multiplier == 1.0) 2.0 else 1.0 }
        }
        tvTemp = TextView(this).apply {
            textSize = 32f
            gravity = Gravity.CENTER
            setPadding(0, 32, 0, 0)
        }
        tvDetail = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 32, 0, 0)
        }
        root.addView(tvWatt)
        root.addView(tvTemp)
        root.addView(tvDetail)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun update() {
        val bm = getSystemService(BATTERY_SERVICE) as BatteryManager
        val intent: Intent? =
            registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        val rawCurrent = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        // Tuỳ máy trả về µA hoặc mA -> tự đoán đơn vị
        val currentMa = (if (abs(rawCurrent) >= 100_000) abs(rawCurrent) / 1000.0
                         else abs(rawCurrent).toDouble()) * multiplier

        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val battTemp = (intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val plugged = (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

        val watts = (currentMa / 1000.0) * (voltageMv / 1000.0)
        tvWatt.text = if (plugged) String.format("%.1f W", watts) else "Chưa cắm sạc"

        // Nhiệt độ
        val chip = readChipTemp()
        val chipText = if (chip != null)
            String.format("Chip (%s): %.1f °C", chip.first, chip.second)
        else "Chip: không đọc được (Android chặn)"

        tvTemp.setTextColor(tempColor(battTemp))
        tvTemp.text = String.format("🌡 Pin: %.1f °C", battTemp)

        tvDetail.text = String.format(
            "%s\nMức nhiệt hệ thống: %s\n\nDòng: %.0f mA (x%.0f)\nĐiện áp pin: %.2f V\nPin: %d%%\n\n(Chạm vào số W để đổi x1/x2)",
            chipText, thermalStatusText(), currentMa, multiplier,
            voltageMv / 1000.0, level * 100 / scale
        )
    }

    private fun tempColor(t: Double): Int = when {
        t < 38 -> Color.parseColor("#4ADE80")
        t < 42 -> Color.parseColor("#FACC15")
        else -> Color.parseColor("#F87171")
    }

    // Đọc nhiệt độ chip từ /sys/class/thermal (nhiều máy Android 10+ chặn việc này)
    private fun readChipTemp(): Pair<String, Double>? {
        val zones = mutableListOf<Pair<String, Double>>()
        try {
            val dirs = File("/sys/class/thermal").listFiles { f ->
                f.name.startsWith("thermal_zone")
            } ?: return null
            for (d in dirs) {
                try {
                    val type = File(d, "type").readText().trim()
                    var t = File(d, "temp").readText().trim().toDouble()
                    if (abs(t) >= 1000) t /= 1000.0
                    if (t in 1.0..150.0) zones.add(type to t)
                } catch (e: Exception) {
                    // bỏ qua vùng không đọc được
                }
            }
        } catch (e: Exception) {
            return null
        }
        if (zones.isEmpty()) return null
        val re = Regex("cpu|soc|gpu|skin|tsens|mtk", RegexOption.IGNORE_CASE)
        val preferred = zones.filter { re.containsMatchIn(it.first) }
        return (if (preferred.isNotEmpty()) preferred else zones).maxByOrNull { it.second }
    }

    private fun thermalStatusText(): String {
        if (Build.VERSION.SDK_INT < 29) return "không hỗ trợ"
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        return when (pm.currentThermalStatus) {
            0 -> "Bình thường"
            1 -> "Nhẹ"
            2 -> "Vừa"
            3 -> "Nặng (máy bị hạ hiệu năng)"
            4 -> "Nguy cấp"
            5 -> "Khẩn cấp"
            6 -> "Sắp tắt máy"
            else -> "không rõ"
        }
    }
}
