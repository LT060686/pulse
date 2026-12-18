package com.example.pulse

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private enum class Mode { IDLE, MEASURE, BEFORE, BREATHING, AFTER }
    private enum class Phase { PLACING, MEASURING }

    companion object {
        private const val MEASURE_MS = 20_000L
        private const val REQ_CAMERA = 1
        private const val BREATH_CYCLES = 6 // 6 циклов по 10 с = 1 минута
        private const val PLACE_MS = 2000L         // столько палец должен лежать ровно перед замером
        private const val DROPOUT_LIMIT_MS = 4000L // дольше без пальца — замер заново
        private const val JUMP_LIMIT = 8.0         // скачок яркости между кадрами = рывок пальцем
    }

    private lateinit var monitor: MonitorView
    private lateinit var heart: AnatomicalHeartView
    private lateinit var previewView: PreviewView
    private lateinit var cameraLabel: TextView
    private lateinit var fingerOverlay: FingerOverlayView
    private lateinit var breathingView: BreathingView
    private lateinit var statusText: TextView
    private lateinit var measureButton: DeviceButton
    private lateinit var breathButton: LinearLayout
    private lateinit var breathTitle: TextView
    private lateinit var breathSubtitle: TextView
    private lateinit var soundButton: TextView

    private val analyzerExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private val detector = PulseDetector()

    @Volatile private var mode = Mode.IDLE
    @Volatile private var cameraActive = false
    // Состояние замера (меняется в потоке анализа кадров)
    @Volatile private var phase = Phase.PLACING
    private var okSince = 0L
    private var measuredMs = 0L
    private var lastFrameTime = 0L
    private var dropoutStart = 0L
    private var settleUntil = 0L
    private var artifactUntil = 0L
    private var lastY = -1.0
    private var lastUiUpdate = 0L
    private var beforeBpm = 0
    private var pendingAction: (() -> Unit)? = null

    // Фильтр для волны на экране
    private var traceInit = false
    private var trend = 0.0
    private var smoothHp = 0.0

    private var beeper: BeepPlayer? = null
    private var soundOn = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_MUSIC
        soundOn = getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("sound", true)
        beeper = BeepPlayer()
        buildUi()
        updateButtons()
        monitor.setStatus("ГОТОВ К ИЗМЕРЕНИЮ")
    }

    // ---------- Интерфейс ----------

    private fun makeButton(label: String, color: Int, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Palette.TEXT)
            gravity = Gravity.CENTER
            background = roundedBg(color, dp(14).toFloat())
            setOnClickListener { onClick() }
        }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(16))
        }

        // Верхняя строка
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(this).apply {
            text = "ПУЛЬСОМЕТР"
            textSize = 20f
            letterSpacing = 0.12f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(MonitorView.HR_GREEN)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        soundButton = TextView(this).apply {
            textSize = 20f
            gravity = Gravity.CENTER
            background = roundedBg(Palette.CARD, dp(12).toFloat())
            setOnClickListener { toggleSound() }
        }
        top.addView(soundButton, LinearLayout.LayoutParams(dp(48), dp(44)).apply { rightMargin = dp(8) })
        top.addView(TextView(this).apply {
            text = "Дневник"
            textSize = 15f
            setTextColor(Palette.TEXT)
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            background = roundedBg(Palette.CARD, dp(12).toFloat())
            setOnClickListener {
                if (mode == Mode.IDLE) startActivity(Intent(this@MainActivity, DiaryActivity::class.java))
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)))
        root.addView(top)

        // Корпус прибора с экраном монитора
        val bezel = FrameLayout(this).apply {
            background = roundedBg(Color.rgb(44, 46, 54), dp(20).toFloat())
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        monitor = MonitorView(this).apply { roundClip(dp(12).toFloat()) }
        bezel.addView(monitor, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, dp(250)
        ))
        root.addView(bezel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14) })

        // Камера и сердце; во время упражнения поверх них круг дыхания
        val stage = FrameLayout(this)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        val camCard = FrameLayout(this).apply {
            background = roundedBg(Color.BLACK, dp(16).toFloat())
            roundClip(dp(16).toFloat())
        }
        previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        camCard.addView(previewView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        cameraLabel = TextView(this).apply {
            text = "КАМЕРА\nвыключена"
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setTextColor(Palette.GRAY)
        }
        camCard.addView(cameraLabel, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        fingerOverlay = FingerOverlayView(this)
        camCard.addView(fingerOverlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        camCard.addView(TextView(this).apply {
            text = "ДАТЧИК"
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(MonitorView.HR_GREEN)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START
        ))
        row.addView(camCard, LinearLayout.LayoutParams(dp(140), LinearLayout.LayoutParams.MATCH_PARENT))

        heart = AnatomicalHeartView(this)
        row.addView(heart, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
            leftMargin = dp(12)
        })

        stage.addView(row, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        breathingView = BreathingView(this).apply {
            visibility = View.GONE
            setBackgroundColor(Palette.BG)
        }
        stage.addView(breathingView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        root.addView(stage, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(200)
        ).apply { topMargin = dp(14) })

        statusText = TextView(this).apply {
            text = "Нажмите «Измерить» и приложите палец к камере"
            textSize = 15f
            setTextColor(Palette.TEXT)
            gravity = Gravity.CENTER
        }
        root.addView(statusText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14) })

        // Главная кнопка прибора — по центру
        measureButton = DeviceButton(this).apply {
            setOnClickListener { onMeasureClicked() }
        }
        root.addView(measureButton, LinearLayout.LayoutParams(dp(150), dp(150)).apply {
            topMargin = dp(12)
            gravity = Gravity.CENTER_HORIZONTAL
        })

        // Дыхательное упражнение — ниже, второстепенная кнопка
        breathButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = roundedBg(Palette.CARD, dp(16).toFloat())
            isClickable = true
            setOnClickListener { onBreathClicked() }
        }
        breathButton.addView(TextView(this).apply {
            text = "🌬"
            textSize = 28f
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = dp(14)
        })
        val breathTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        breathTitle = TextView(this).apply {
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Palette.TEXT)
        }
        breathSubtitle = TextView(this).apply {
            textSize = 13f
            setTextColor(Palette.GRAY)
        }
        breathTexts.addView(breathTitle)
        breathTexts.addView(breathSubtitle)
        breathButton.addView(breathTexts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        breathButton.addView(TextView(this).apply {
            text = "›"
            textSize = 26f
            setTextColor(Palette.GRAY)
        })
        root.addView(breathButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) })

        root.addView(TextView(this).apply {
            text = "Не медицинский прибор. Результат примерный."
            textSize = 12f
            setTextColor(Palette.GRAY)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Palette.BG)
            isFillViewport = true
            addView(root)
        }
        setContentView(scroll)
        updateSoundButton()
    }

    private fun updateButtons() {
        val breathingFlow = mode == Mode.BEFORE || mode == Mode.BREATHING || mode == Mode.AFTER
        measureButton.label = if (mode == Mode.MEASURE) "СТОП" else "ИЗМЕРИТЬ"
        measureButton.active = mode == Mode.MEASURE
        measureButton.alpha = if (breathingFlow) 0.4f else 1f
        breathTitle.text = if (breathingFlow) "Остановить упражнение" else "Дыхательное упражнение"
        breathSubtitle.text = if (breathingFlow) "Нажмите, чтобы прервать" else "Спокойное дыхание для снижения пульса"
        breathButton.alpha = if (mode == Mode.MEASURE) 0.4f else 1f
        breathButton.background = roundedBg(
            if (breathingFlow) Color.rgb(120, 30, 40) else Palette.CARD, dp(16).toFloat()
        )
    }

    private fun showBreathing(show: Boolean) {
        breathingView.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun toggleSound() {
        soundOn = !soundOn
        getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("sound", soundOn).apply()
        updateSoundButton()
    }

    private fun updateSoundButton() {
        soundButton.text = if (soundOn) "🔊" else "🔇"
    }

    private fun onBeat() {
        monitor.beat()
        heart.beat()
        if (soundOn) beeper?.play()
    }

    private fun stepLabel(): String = when (mode) {
        Mode.BEFORE -> "ЗАМЕР ДО"
        Mode.AFTER -> "ЗАМЕР ПОСЛЕ"
        else -> "ИЗМЕРЕНИЕ"
    }

    private fun stepHint(): String = when (mode) {
        Mode.BEFORE -> "Шаг 1 из 3: замер до упражнения."
        Mode.AFTER -> "Шаг 3 из 3: замер после упражнения."
        else -> "Не двигайтесь, дышите спокойно."
    }

    // ---------- Кнопки ----------

    private fun onMeasureClicked() {
        when (mode) {
            Mode.MEASURE -> {
                cancelAll()
                statusText.text = "Измерение остановлено"
            }
            Mode.IDLE -> withCameraPermission {
                mode = Mode.MEASURE
                updateButtons()
                statusText.text = "Закройте пальцем заднюю камеру и вспышку, без нажима"
                startCamera()
            }
            else -> {}
        }
    }

    private fun onBreathClicked() {
        when (mode) {
            Mode.BEFORE, Mode.BREATHING, Mode.AFTER -> {
                cancelAll()
                statusText.text = "Упражнение остановлено"
            }
            Mode.IDLE -> withCameraPermission {
                mode = Mode.BEFORE
                updateButtons()
                statusText.text = "Шаг 1 из 3: замер до упражнения.\nЗакройте пальцем камеру и вспышку"
                startCamera()
            }
            else -> {}
        }
    }

    private fun withCameraPermission(action: () -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            action()
        } else {
            pendingAction = action
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), REQ_CAMERA)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CAMERA) {
            val action = pendingAction
            pendingAction = null
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                action?.invoke()
            } else {
                statusText.text = "Без доступа к камере пульс не измерить"
            }
        }
    }

    // ---------- Камера ----------

    @Suppress("DEPRECATION")
    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (mode == Mode.IDLE || mode == Mode.BREATHING) return@addListener
            val provider = future.get()
            cameraProvider = provider

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(320, 240))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(analyzerExecutor) { image -> analyze(image) }

            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
                )
                camera?.cameraControl?.enableTorch(true)
            } catch (e: Exception) {
                cancelAll()
                statusText.text = "Не удалось открыть камеру: ${e.message}"
                return@addListener
            }

            resetMeasurementState()
            cameraActive = true
            cameraLabel.visibility = View.GONE
            fingerOverlay.update(FingerState.NONE, 0f, 0f)
            monitor.setBpm(0)
            monitor.setSignalLevel(0)
            monitor.clearTrace()
            monitor.setStatus("ПОМЕСТИТЕ ПАЛЕЦ", MonitorView.ALARM_YELLOW, blink = true)
            monitor.timerText = ""
            statusText.text = placingHint(FingerState.NONE)
        }, ContextCompat.getMainExecutor(this))
    }

    /** Всё, что считает анализатор кадров, обнуляется перед новым замером. */
    private fun resetMeasurementState() {
        detector.reset()
        phase = Phase.PLACING
        okSince = 0L
        measuredMs = 0L
        lastFrameTime = 0L
        dropoutStart = 0L
        settleUntil = 0L
        artifactUntil = 0L
        lastY = -1.0
        traceInit = false
        lastUiUpdate = 0L
    }

    private fun stopCamera() {
        cameraActive = false
        try {
            camera?.cameraControl?.enableTorch(false)
        } catch (_: Exception) {
        }
        cameraProvider?.unbindAll()
        camera = null
        cameraLabel.visibility = View.VISIBLE
        fingerOverlay.update(FingerState.OFF, 0f, 0f)
        monitor.setSignalLevel(0)
    }

    private fun cancelAll() {
        stopCamera()
        breathingView.stop()
        showBreathing(false)
        mode = Mode.IDLE
        updateButtons()
        monitor.setStatus("ГОТОВ К ИЗМЕРЕНИЮ")
        monitor.timerText = ""
    }

    private fun formatTime(ms: Long): String {
        val s = (ms / 1000).toInt()
        return "%d:%02d".format(s / 60, s % 60)
    }

    private fun placingHint(state: FingerState): String = when (state) {
        FingerState.NONE, FingerState.OFF ->
            "${stepHint()}\nПриложите подушечку пальца к задней камере и вспышке"
        FingerState.PARTIAL ->
            "Палец закрывает камеру не полностью.\nСдвиньте его так, чтобы закрыть и камеру, и вспышку"
        FingerState.DARK ->
            "Слишком темно. Прижмите палец легче, без силы"
        FingerState.SETTLING ->
            "Хорошо! Держите палец неподвижно…"
        FingerState.OK ->
            "Палец лежит правильно"
    }

    /** Класс кадра по яркости и красноте. */
    private fun classify(stats: FrameStats): FingerState = when {
        stats.coverage < 0.35f -> FingerState.NONE
        stats.coverage < 0.85f -> FingerState.PARTIAL
        stats.centerY < 22.0 -> FingerState.DARK
        else -> FingerState.OK
    }

    private fun signalLevel(): Int {
        val a = detector.amplitude()
        return when {
            a < 0.05 -> 1
            a < 0.15 -> 2
            a < 0.35 -> 3
            a < 0.8 -> 4
            else -> 5
        }
    }

    private fun analyze(image: ImageProxy) {
        try {
            if (!cameraActive) return
            val now = SystemClock.elapsedRealtime()
            val stats = frameStats(image)
            val y = stats.centerY
            val fingerOk = classify(stats) == FingerState.OK
            val jump = fingerOk && lastY >= 0 && kotlin.math.abs(y - lastY) > JUMP_LIMIT
            lastY = if (fingerOk) y else -1.0
            val dt = if (lastFrameTime == 0L) 0L else minOf(now - lastFrameTime, 100L)
            lastFrameTime = now

            var overlayState = classify(stats)
            var progress = 0f
            var beat = false
            var restarted = false
            var finished = false

            when (phase) {
                Phase.PLACING -> {
                    if (fingerOk && !jump) {
                        if (okSince == 0L) okSince = now
                        progress = (now - okSince).toFloat() / PLACE_MS
                        overlayState = FingerState.SETTLING
                        if (now - okSince >= PLACE_MS) {
                            // Палец лёг правильно и не двигается: начинаем замер
                            phase = Phase.MEASURING
                            detector.reset()
                            measuredMs = 0L
                            settleUntil = now + 300
                            overlayState = FingerState.OK
                        }
                    } else {
                        okSince = 0L
                    }
                }
                Phase.MEASURING -> {
                    if (!fingerOk) {
                        // Сигнал пропал: таймер на паузе, запись рвётся
                        if (dropoutStart == 0L) {
                            dropoutStart = now
                            detector.markGap()
                        }
                        if (now - dropoutStart > DROPOUT_LIMIT_MS) {
                            // Слишком долго без пальца: начинаем заново
                            phase = Phase.PLACING
                            okSince = 0L
                            measuredMs = 0L
                            dropoutStart = 0L
                            detector.reset()
                            restarted = true
                        }
                    } else {
                        overlayState = FingerState.OK
                        if (dropoutStart != 0L) {
                            dropoutStart = 0L
                            settleUntil = now + 700 // даём сигналу успокоиться
                        }
                        if (jump) {
                            // Рывок пальцем: разрыв записи, короткая пауза
                            detector.markGap()
                            settleUntil = now + 600
                            artifactUntil = now + 1200
                        }
                        if (now >= settleUntil) {
                            detector.add(now, -y)
                            measuredMs += dt
                            beat = detector.pollBeat()
                        }
                        if (measuredMs >= MEASURE_MS) {
                            cameraActive = false
                            finished = true
                        }
                    }
                }
            }

            if (finished) {
                val result = detector.result()
                runOnUiThread { onMeasurementDone(result) }
                return
            }

            // Волна на экране: убираем медленный дрейф и сглаживаем
            var sample = Float.NaN
            if (fingerOk && !jump) {
                val v = -y
                if (!traceInit) {
                    trend = v
                    smoothHp = 0.0
                    traceInit = true
                }
                trend += 0.04 * (v - trend)
                smoothHp += 0.5 * ((v - trend) - smoothHp)
                sample = smoothHp.toFloat()
            } else if (!fingerOk) {
                traceInit = false
            }

            val slowUpdate = now - lastUiUpdate > 200 || restarted
            if (slowUpdate) lastUiUpdate = now
            val bpm = if (slowUpdate && phase == Phase.MEASURING) detector.bpm() else -1
            val level = if (slowUpdate) (if (fingerOk) signalLevel() else 0) else -1
            val phaseNow = phase
            val measured = measuredMs
            val dropped = dropoutStart != 0L
            val artifact = now < artifactUntil
            val coverage = stats.coverage
            val placingState = classify(stats)

            runOnUiThread {
                if (!cameraActive) return@runOnUiThread
                if (!sample.isNaN()) monitor.addSample(now, sample)
                if (beat) onBeat()
                fingerOverlay.update(overlayState, progress, coverage)
                if (!slowUpdate) return@runOnUiThread

                if (level >= 0) monitor.setSignalLevel(level)
                if (restarted) {
                    monitor.setBpm(0)
                    monitor.clearTrace()
                }
                when (phaseNow) {
                    Phase.PLACING -> {
                        monitor.timerText = ""
                        when (placingState) {
                            FingerState.OK -> monitor.setStatus("ПОДГОТОВКА")
                            FingerState.PARTIAL -> monitor.setStatus("ЗАКРОЙТЕ КАМЕРУ", MonitorView.ALARM_YELLOW, blink = true)
                            FingerState.DARK -> monitor.setStatus("СЛАБАЯ ПОДСВЕТКА", MonitorView.ALARM_YELLOW, blink = true)
                            else -> monitor.setStatus("ПОМЕСТИТЕ ПАЛЕЦ", MonitorView.ALARM_YELLOW, blink = true)
                        }
                        statusText.text = if (restarted) {
                            "Палец убран слишком надолго — замер начнётся заново.\nПриложите палец к камере"
                        } else {
                            placingHint(if (placingState == FingerState.OK) FingerState.SETTLING else placingState)
                        }
                    }
                    Phase.MEASURING -> {
                        if (bpm > 0) monitor.setBpm(bpm)
                        monitor.timerText = "${formatTime(measured)} / ${formatTime(MEASURE_MS)}"
                        when {
                            dropped -> {
                                monitor.setStatus("СИГНАЛ ПОТЕРЯН", MonitorView.ALARM_YELLOW, blink = true)
                                statusText.text = "Сигнал пропал, замер на паузе.\nВерните палец на камеру"
                            }
                            artifact -> {
                                monitor.setStatus("ПОМЕХИ", MonitorView.ALARM_YELLOW)
                                statusText.text = "Палец сдвинулся. Держите его неподвижно"
                            }
                            else -> {
                                monitor.setStatus(stepLabel())
                                statusText.text = stepHint()
                            }
                        }
                    }
                }
            }
        } finally {
            image.close()
        }
    }

    private class FrameStats(val coverage: Float, val centerY: Double)

    /**
     * Делит кадр на 6x6 участков и считает, какая доля из них «красная и светлая»
     * (палец под вспышкой), а также среднюю яркость центра кадра — по ней считается пульс.
     */
    private fun frameStats(image: ImageProxy): FrameStats {
        val w = image.width
        val h = image.height
        val yPlane = image.planes[0]
        val vPlane = image.planes[2]
        val yBuf = yPlane.buffer
        val vBuf = vPlane.buffer

        val cells = 6
        var covered = 0
        var centerSum = 0L
        var centerCount = 0
        for (cy in 0 until cells) {
            for (cx in 0 until cells) {
                val x0 = w * (cx * 2 + 1) / (cells * 2)   // центр участка
                val y0 = h * (cy * 2 + 1) / (cells * 2)
                var ySum = 0
                var vSum = 0
                var n = 0
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val px = (x0 + dx * 3).coerceIn(0, w - 2)
                        val py = (y0 + dy * 3).coerceIn(0, h - 2)
                        ySum += yBuf.get(py * yPlane.rowStride + px * yPlane.pixelStride).toInt() and 0xFF
                        vSum += vBuf.get((py / 2) * vPlane.rowStride + (px / 2) * vPlane.pixelStride).toInt() and 0xFF
                        n++
                    }
                }
                val yMean = ySum / n
                val vMean = vSum / n
                if (vMean > 135 && yMean > 18) covered++
            }
        }

        // Центр кадра: плотная выборка для сигнала пульса
        var row = h / 4
        while (row < h * 3 / 4) {
            var col = w / 4
            while (col < w * 3 / 4) {
                centerSum += yBuf.get(row * yPlane.rowStride + col * yPlane.pixelStride).toInt() and 0xFF
                centerCount++
                col += 4
            }
            row += 4
        }
        return FrameStats(
            covered.toFloat() / (cells * cells),
            centerSum.toDouble() / maxOf(1, centerCount)
        )
    }

    // ---------- Результаты ----------

    private fun onMeasurementDone(result: PulseResult) {
        val finished = mode
        val bpm = if (result.reliable) result.bpm else 0
        stopCamera()
        monitor.timerText = ""

        when (finished) {
            Mode.MEASURE -> {
                mode = Mode.IDLE
                updateButtons()
                if (bpm > 0) {
                    monitor.setBpm(bpm)
                    monitor.setStatus("ГОТОВО")
                    statusText.text = "Готово! Пульс: $bpm уд/мин"
                    askTagAndSave(bpm)
                } else {
                    showFail()
                }
            }
            Mode.BEFORE -> {
                if (bpm <= 0) {
                    mode = Mode.IDLE
                    updateButtons()
                    showFail()
                    return
                }
                beforeBpm = bpm
                monitor.setBpm(bpm)
                monitor.setStatus("ДЫХАТЕЛЬНОЕ УПРАЖНЕНИЕ", MonitorView.PLETH_CYAN)
                mode = Mode.BREATHING
                updateButtons()
                statusText.text = "Шаг 2 из 3: пульс до — $bpm.\nУберите палец и дышите вместе с кругом"
                showBreathing(true)
                breathingView.start(BREATH_CYCLES) { onBreathingDone() }
            }
            Mode.AFTER -> {
                mode = Mode.IDLE
                updateButtons()
                if (bpm <= 0) {
                    showFail()
                    return
                }
                monitor.setBpm(bpm)
                monitor.setStatus("ГОТОВО")
                val now = System.currentTimeMillis()
                DiaryStore.add(this, Measurement(now - 1, beforeBpm, DiaryStore.TAG_BEFORE))
                DiaryStore.add(this, Measurement(now, bpm, DiaryStore.TAG_AFTER))
                statusText.text = "Упражнение завершено. Результат сохранён в дневник"
                showBreathResult(beforeBpm, bpm)
            }
            else -> {}
        }
    }

    private fun onBreathingDone() {
        if (mode != Mode.BREATHING) return
        showBreathing(false)
        mode = Mode.AFTER
        updateButtons()
        statusText.text = "Шаг 3 из 3: снова закройте пальцем камеру и вспышку"
        startCamera()
    }

    private fun showFail() {
        monitor.setBpm(0)
        monitor.setStatus("СИГНАЛ НЕСТАБИЛЕН", MonitorView.ALARM_RED)
        statusText.text = "Не удалось надёжно измерить: сигнал был неровным.\n" +
            "Сядьте, положите руку на стол, приложите палец без нажима и не двигайтесь"
    }

    /** Окно результата, затем (если сохранить) выбор метки. */
    private fun askTagAndSave(bpm: Int) {
        ResultDialogs.showResult(this, bpm,
            onSave = {
                ResultDialogs.chooseTag(this, bpm) { tag ->
                    DiaryStore.add(this, Measurement(System.currentTimeMillis(), bpm, tag))
                    statusText.text = "Сохранено в дневник: $bpm уд/мин, «$tag»"
                }
            },
            onDiscard = {
                statusText.text = "Результат не сохранён"
            }
        )
    }

    private fun showBreathResult(before: Int, after: Int) {
        ResultDialogs.showBreathResult(this, before, after)
    }

    // ---------- Жизненный цикл ----------

    override fun onPause() {
        super.onPause()
        if (mode != Mode.IDLE) {
            cancelAll()
            statusText.text = "Измерение прервано"
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        analyzerExecutor.shutdown()
        beeper?.release()
        beeper = null
    }
}
