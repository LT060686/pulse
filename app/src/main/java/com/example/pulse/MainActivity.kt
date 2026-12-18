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

    companion object {
        private const val MEASURE_MS = 20_000L
        private const val REQ_CAMERA = 1
        private const val BREATH_CYCLES = 6 // 6 циклов по 10 с = 1 минута
    }

    private lateinit var monitor: MonitorView
    private lateinit var heart: AnatomicalHeartView
    private lateinit var previewView: PreviewView
    private lateinit var cameraLabel: TextView
    private lateinit var breathingView: BreathingView
    private lateinit var statusText: TextView
    private lateinit var measureButton: TextView
    private lateinit var breathButton: TextView
    private lateinit var soundButton: TextView

    private val analyzerExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private val detector = PulseDetector()

    @Volatile private var mode = Mode.IDLE
    @Volatile private var cameraActive = false
    @Volatile private var startTime = 0L
    private var lastUiUpdate = 0L
    private var fingerWasOn = true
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
        camCard.addView(TextView(this).apply {
            text = "ДАТЧИК"
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(MonitorView.HR_GREEN)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START
        ))
        row.addView(camCard, LinearLayout.LayoutParams(dp(130), LinearLayout.LayoutParams.MATCH_PARENT))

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
            text = "«Измерить» — обычный замер.\n«Дыхание» — упражнение с замером до и после."
            textSize = 15f
            setTextColor(Palette.TEXT)
            gravity = Gravity.CENTER
        }
        root.addView(statusText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14) })

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        measureButton = makeButton("Измерить", Palette.RED) { onMeasureClicked() }
        breathButton = makeButton("Дыхание", Palette.CARD) { onBreathClicked() }
        buttons.addView(measureButton, LinearLayout.LayoutParams(0, dp(56), 1f).apply { rightMargin = dp(6) })
        buttons.addView(breathButton, LinearLayout.LayoutParams(0, dp(56), 1f).apply { leftMargin = dp(6) })
        root.addView(buttons, LinearLayout.LayoutParams(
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
        measureButton.text = if (mode == Mode.MEASURE) "Стоп" else "Измерить"
        breathButton.text = if (breathingFlow) "Стоп" else "Дыхание"
        measureButton.alpha = if (breathingFlow) 0.4f else 1f
        breathButton.alpha = if (mode == Mode.MEASURE) 0.4f else 1f
        breathButton.background = roundedBg(
            if (breathingFlow) Palette.RED else Palette.CARD, dp(14).toFloat()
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

            detector.reset()
            traceInit = false
            fingerWasOn = true
            startTime = SystemClock.elapsedRealtime()
            cameraActive = true
            cameraLabel.visibility = View.GONE
            monitor.setBpm(0)
            monitor.clearTrace()
            monitor.setStatus(stepLabel())
            monitor.timerText = ""
        }, ContextCompat.getMainExecutor(this))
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

    private fun analyze(image: ImageProxy) {
        try {
            if (!cameraActive) return
            val now = SystemClock.elapsedRealtime()
            val means = frameMeans(image)
            val brightness = means[0]
            val redness = means[1]
            // Палец под вспышкой даёт красную картинку
            val fingerOn = redness > 138 && brightness > 30

            if (!fingerOn) {
                detector.reset()
                traceInit = false
                startTime = now
                if (fingerWasOn || now - lastUiUpdate > 500) {
                    fingerWasOn = false
                    lastUiUpdate = now
                    runOnUiThread {
                        if (!cameraActive) return@runOnUiThread
                        monitor.setStatus("ПАЛЕЦ НЕ ОБНАРУЖЕН", MonitorView.ALARM_YELLOW, blink = true)
                        monitor.setBpm(0)
                        monitor.clearTrace()
                        monitor.timerText = ""
                        statusText.text = "${stepHint()}\nЗакройте пальцем камеру и вспышку"
                    }
                }
                return
            }

            // Кровь затемняет палец, поэтому переворачиваем знак: удар = пик
            val v = -brightness
            detector.add(now, v)

            // Волна для экрана: убираем медленный дрейф и сглаживаем
            if (!traceInit) {
                trend = v
                smoothHp = 0.0
                traceInit = true
            }
            trend += 0.04 * (v - trend)
            smoothHp += 0.5 * ((v - trend) - smoothHp)
            val sample = smoothHp.toFloat()
            val beat = detector.pollBeat()
            val justFound = !fingerWasOn
            fingerWasOn = true

            val elapsed = now - startTime
            if (elapsed >= MEASURE_MS) {
                cameraActive = false
                val bpm = detector.bpm()
                runOnUiThread { onMeasurementDone(bpm) }
                return
            }

            val updateNumbers = now - lastUiUpdate > 250 || justFound
            if (updateNumbers) lastUiUpdate = now
            val bpm = if (updateNumbers) detector.bpm() else -1

            runOnUiThread {
                if (!cameraActive) return@runOnUiThread
                monitor.addSample(now, sample)
                if (beat) onBeat()
                if (updateNumbers) {
                    if (justFound) monitor.setStatus(stepLabel())
                    if (bpm > 0) monitor.setBpm(bpm)
                    monitor.timerText = "${formatTime(elapsed)} / ${formatTime(MEASURE_MS)}"
                    statusText.text = stepHint()
                }
            }
        } finally {
            image.close()
        }
    }

    /** Средняя яркость (Y) и краснота (V) в центре кадра. */
    private fun frameMeans(image: ImageProxy): DoubleArray {
        val w = image.width
        val h = image.height
        val yPlane = image.planes[0]
        val vPlane = image.planes[2]
        val yBuf = yPlane.buffer
        val vBuf = vPlane.buffer

        val x0 = w / 4
        val x1 = w * 3 / 4
        val y0 = h / 4
        val y1 = h * 3 / 4

        var ySum = 0L
        var yCount = 0
        var row = y0
        while (row < y1) {
            var col = x0
            while (col < x1) {
                ySum += yBuf.get(row * yPlane.rowStride + col * yPlane.pixelStride).toInt() and 0xFF
                yCount++
                col += 4
            }
            row += 4
        }

        var vSum = 0L
        var vCount = 0
        row = y0 / 2
        while (row < y1 / 2) {
            var col = x0 / 2
            while (col < x1 / 2) {
                vSum += vBuf.get(row * vPlane.rowStride + col * vPlane.pixelStride).toInt() and 0xFF
                vCount++
                col += 2
            }
            row += 2
        }

        return doubleArrayOf(
            ySum.toDouble() / maxOf(1, yCount),
            vSum.toDouble() / maxOf(1, vCount)
        )
    }

    // ---------- Результаты ----------

    private fun onMeasurementDone(bpm: Int) {
        val finished = mode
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
        monitor.setStatus("НЕ УДАЛОСЬ ИЗМЕРИТЬ", MonitorView.ALARM_RED)
        statusText.text = "Не получилось. Держите палец неподвижно, без нажима, и попробуйте ещё раз"
    }

    private fun askTagAndSave(bpm: Int) {
        val tags = DiaryStore.TAGS.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Пульс $bpm уд/мин. Добавить метку:")
            .setItems(tags) { _, which ->
                DiaryStore.add(this, Measurement(System.currentTimeMillis(), bpm, tags[which]))
                statusText.text = "Сохранено в дневник: $bpm уд/мин, «${tags[which]}»"
            }
            .setNegativeButton("Не сохранять", null)
            .show()
    }

    private fun showBreathResult(before: Int, after: Int) {
        val diff = after - before
        val comment = when {
            diff < 0 -> "Пульс снизился на ${-diff}. Дыхание помогло расслабиться 👍"
            diff == 0 -> "Пульс не изменился."
            else -> "Пульс вырос на $diff. Попробуйте дышать медленнее и спокойнее."
        }
        AlertDialog.Builder(this)
            .setTitle("Результат упражнения")
            .setMessage("До: $before уд/мин\nПосле: $after уд/мин\n\n$comment")
            .setPositiveButton("Отлично", null)
            .show()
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
