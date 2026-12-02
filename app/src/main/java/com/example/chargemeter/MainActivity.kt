package com.example.chargemeter

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.math.abs

class MainActivity : Activity() {

    // Chạm vào số W để đổi hệ số x1 / x2.
    // Máy SuperVOOC (pin 2 cell) có thể chỉ báo dòng của 1 cell -> dùng x2.
    private var multiplier = 1.0
    private var designMah: Double? = null

    private lateinit var tvWatt: TextView
    private lateinit var tvSub: TextView
    private lateinit var bodyCharge: TextView
    private lateinit var bodyBattery: TextView
    private lateinit var bodyTemp: TextView
    private val handler = Handler(Looper.getMainLooper())

    private val ticker = object : Runnable {
        override fun run() {
            update()
            handler.postDelayed(this, 1000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        designMah = readDesignCapacity()

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#101418"))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(40), dp(16), dp(32))
        }
        scroll.addView(root)

        tvWatt = TextView(this).apply {
            textSize = 56f
            setTextColor(Color.parseColor("#4ADE80"))
            gravity = Gravity.CENTER
            text = "-- W"
            setOnClickListener { multiplier = if (multiplier == 1.0) 2.0 else 1.0 }
        }
        tvSub = TextView(this).apply {
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(8))
        }
        root.addView(tvWatt)
        root.addView(tvSub)

        bodyCharge = addCard(root, "SẠC")
        bodyBattery = addCard(root, "PIN")
        bodyTemp = addCard(root, "NHIỆT ĐỘ")

        root.addView(TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#8FA3B8"))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
            text = "Chạm vào số W để đổi hệ số dòng x1/x2.\nThời gian sạc đầy chỉ là ước tính, giai đoạn cuối thường sạc chậm hơn."
        })
        setContentView(scroll)
    }

    private fun addCard(parent: LinearLayout, title: String): TextView {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1B222B"))
                cornerRadius = dp(16).toFloat()
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        box.addView(TextView(this).apply {
            text = title
            textSize = 13f
            setTextColor(Color.parseColor("#8FA3B8"))
        })
        val body = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.WHITE)
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(0f, 1.2f)
        }
        box.addView(body)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) }
        parent.addView(box, lp)
        return body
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
        val i: Intent? = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val health = i?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0) ?: 0
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (scale > 0) level * 100 / scale else level
        val voltageMv = i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val battTemp = (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0

        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING
        val isFull = status == BatteryManager.BATTERY_STATUS_FULL

        // Dòng điện (tự đoán đơn vị µA hoặc mA)
        val rawCurrent = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa = (if (abs(rawCurrent) >= 100_000) abs(rawCurrent) / 1000.0
                         else abs(rawCurrent).toDouble()) * multiplier
        val watts = (currentMa / 1000.0) * (voltageMv / 1000.0)

        // Dung lượng hiện còn (mAh) từ bộ đếm điện tích
        val counterRaw = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val counterMah: Double? = if (counterRaw > 0)
            (if (counterRaw >= 100_000) counterRaw / 1000.0 else counterRaw.toDouble())
        else null
        // Dung lượng đầy ước tính (chỉ đáng tin khi pin >= 15%)
        val estFull: Double? = if (counterMah != null && pct >= 15) counterMah * 100.0 / pct else null
        val design = designMah

        // ===== Màn hình trên cùng =====
        tvWatt.text = when {
            isCharging -> String.format("%.1f W", watts)
            isFull -> "Đã đầy"
            plugged != 0 -> "Đã cắm, không sạc"
            else -> "Chưa cắm sạc"
        }
        tvSub.setTextColor(tempColor(battTemp))
        tvSub.text = String.format("%d%%  •  🌡 %.1f °C", pct, battTemp)

        // ===== Thẻ SẠC =====
        var ownMin: Double? = null
        if (isCharging && estFull != null && counterMah != null && currentMa > 100) {
            ownMin = (estFull - counterMah) / currentMa * 60.0
        }
        var sysMin: Double? = null
        if (isCharging && Build.VERSION.SDK_INT >= 28) {
            val ms = bm.computeChargeTimeRemaining()
            if (ms > 0) sysMin = ms / 60000.0
        }
        val timeText = when {
            isFull -> "Đã đầy"
            !isCharging -> "—"
            ownMin != null && ownMin >= 0 -> "~" + fmtMin(ownMin)
            sysMin != null -> "~" + fmtMin(sysMin)
            else -> "Đang tính..."
        }
        val charge = mutableListOf<String>()
        charge.add("Trạng thái: " + statusText(status))
        charge.add("Nguồn: " + pluggedText(plugged))
        charge.add(String.format("Dòng: %.0f mA (x%.0f)", currentMa, multiplier))
        charge.add(String.format("Điện áp pin: %.2f V", voltageMv / 1000.0))
        charge.add("Sạc đầy sau: $timeText")
        if (sysMin != null && ownMin != null) charge.add("Hệ thống ước tính: ~" + fmtMin(sysMin))
        bodyCharge.text = charge.joinToString("\n")

        // ===== Thẻ PIN =====
        val bat = mutableListOf<String>()
        bat.add("Mức pin: $pct%")
        if (counterMah != null) bat.add(String.format("Dung lượng hiện còn: %.0f mAh", counterMah))
        if (estFull != null) bat.add(String.format("Dung lượng đầy ước tính: %.0f mAh", estFull))
        else bat.add("Dung lượng đầy ước tính: cần pin từ 15% trở lên")
        if (design != null) {
            bat.add(String.format("Dung lượng gốc (nhà sản xuất): %.0f mAh", design))
            if (estFull != null) {
                bat.add(String.format("Sức khoẻ pin ước tính: %.0f%%", minOf(100.0, estFull / design * 100.0)))
            }
        } else {
            bat.add("Dung lượng gốc: máy không cung cấp")
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val cycles = i?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1) ?: -1
            if (cycles > 0) bat.add("Chu kỳ sạc: $cycles")
        }
        bat.add("Tình trạng: " + healthText(health))
        bodyBattery.text = bat.joinToString("\n")

        // ===== Thẻ NHIỆT ĐỘ =====
        val chip = readChipTemp()
        val chipText = if (chip != null) String.format("Chip (%s): %.1f °C", chip.first, chip.second)
                       else "Chip: không đọc được (Android chặn)"
        bodyTemp.text = String.format(
            "Pin: %.1f °C\n%s\nMức nhiệt hệ thống: %s",
            battTemp, chipText, thermalStatusText()
        )
    }

    private fun fmtMin(m: Double): String {
        val t = m.toInt()
        val h = t / 60
        val mm = t % 60
        return if (h > 0) "$h giờ $mm phút" else "$mm phút"
    }

    private fun statusText(s: Int) = when (s) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "Đang sạc"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "Đang xả"
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Không sạc"
        BatteryManager.BATTERY_STATUS_FULL -> "Đã đầy"
        else -> "Không rõ"
    }

    private fun pluggedText(p: Int): String = when {
        (p and 1) != 0 -> "Củ sạc (AC)"
        (p and 2) != 0 -> "Cổng USB"
        (p and 4) != 0 -> "Sạc không dây"
        (p and 8) != 0 -> "Dock"
        else -> "Không cắm"
    }

    private fun healthText(h: Int) = when (h) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "Tốt"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Quá nóng"
        BatteryManager.BATTERY_HEALTH_DEAD -> "Hỏng"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Quá áp"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Lỗi không xác định"
        BatteryManager.BATTERY_HEALTH_COLD -> "Quá lạnh"
        else -> "Không rõ"
    }

    private fun tempColor(t: Double): Int = when {
        t < 38 -> Color.parseColor("#4ADE80")
        t < 42 -> Color.parseColor("#FACC15")
        else -> Color.parseColor("#F87171")
    }

    // Dung lượng gốc của pin theo cấu hình hệ thống (mAh), có thể không đọc được
    private fun readDesignCapacity(): Double? {
        return try {
            val cls = Class.forName("com.android.internal.os.PowerProfile")
            val obj = cls.getConstructor(Context::class.java).newInstance(this)
            val v = (cls.getMethod("getBatteryCapacity").invoke(obj) as Number).toDouble()
            if (v in 1000.0..20000.0) v else null
        } catch (e: Throwable) {
            null
        }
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
