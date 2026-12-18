package com.example.pulse

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.AudioManager
import android.media.ToneGenerator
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
import androidx.camera.lifecycle.ProcessCameraProvider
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

    private lateinit var heartView: HeartView
    private lateinit var breathingView: BreathingView
    private lateinit var qualityText: TextView
    private lateinit var graph: PulseGraphView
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
    private var beforeBpm = 0
    private var pendingAction: (() -> Unit)? = null

    private var toneGenerator: ToneGenerator? = null
    private var soundOn = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        soundOn = getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("sound", true)
        toneGenerator = try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 70)
        } catch (_: Exception) {
            null
        }
        buildUi()
        updateButtons()
    }

    // ---------- Интерфейс ----------

    private fun makeButton(label: String, color: Int, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Palette.TEXT)
            gravity = Gravity.CENTER
            background = roundedBg(color, dp(16).toFloat())
            setOnClickListener { onClick() }
        }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(24), dp(20), dp(20))
        }

        // Верхняя строка: название, звук, дневник
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(this).apply {
            text = "Пульсометр"
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Palette.TEXT)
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
        root.addView(top, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // Сердце и круг дыхания на одном месте
        val stage = FrameLayout(this)
        heartView = HeartView(this)
        breathingView = BreathingView(this).apply { visibility = View.GONE }
        stage.addView(heartView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        stage.addView(breathingView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        root.addView(stage, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(260)
        ).apply { topMargin = dp(12) })

        qualityText = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Palette.GRAY)
        }
        root.addView(qualityText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) })

        graph = PulseGraphView(this).apply {
            background = roundedBg(Palette.CARD, dp(14).toFloat())
        }
        root.addView(graph, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(110)
        ).apply { topMargin = dp(12) })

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
        ).apply { topMargin = dp(18) })

        root.addView(TextView(this).apply {
            text = "Не медицинский прибор. Результат примерный."
            textSize = 12f
            setTextColor(Palette.GRAY)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) })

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
            if (breathingFlow) Palette.RED else Palette.CARD, dp(16).toFloat()
        )
    }

    private fun showBreathing(show: Boolean) {
        breathingView.visibility = if (show) View.VISIBLE else View.GONE
        heartView.visibility = if (show) View.INVISIBLE else View.VISIBLE
    }

    private fun toggleSound() {
        soundOn = !soundOn
        getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("sound", soundOn).apply()
        updateSoundButton()
    }

    private fun updateSoundButton() {
        soundButton.text = if (soundOn) "🔊" else "🔇"
    }

    private fun beep() {
        if (!soundOn) return
        try {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 70)
        } catch (_: Exception) {
        }
    }

    private fun showQuality(q: SignalQuality?) {
        when (q) {
            null -> {
                qualityText.text = "● Палец не обнаружен"
                qualityText.setTextColor(Palette.RED)
            }
            SignalQuality.WAITING -> {
                qualityText.text = "● Настраиваюсь на сигнал…"
                qualityText.setTextColor(Palette.GRAY)
            }
            SignalQuality.GOOD -> {
                qualityText.text = "● Сигнал: хорошо"
                qualityText.setTextColor(Palette.GREEN)
            }
            SignalQuality.MOVING -> {
                qualityText.text = "● Двигаете пальцем"
                qualityText.setTextColor(Palette.ORANGE)
            }
            SignalQuality.PRESSING -> {
                qualityText.text = "● Слишком сильно давите"
                qualityText.setTextColor(Palette.ORANGE)
            }
        }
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
                statusText.text = "Закройте пальцем заднюю камеру и вспышку"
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

            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(320, 240))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(analyzerExecutor) { image -> analyze(image) }

            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, analysis)
                camera?.cameraControl?.enableTorch(true)
            } catch (e: Exception) {
                cancelAll()
                statusText.text = "Не удалось открыть камеру: ${e.message}"
                return@addListener
            }

            detector.reset()
            startTime = SystemClock.elapsedRealtime()
            cameraActive = true
            heartView.bpmText = "--"
            graph.setData(DoubleArray(0))
            showQuality(SignalQuality.WAITING)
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
    }

    private fun cancelAll() {
        stopCamera()
        breathingView.stop()
        showBreathing(false)
        mode = Mode.IDLE
        qualityText.text = ""
        updateButtons()
    }

    private fun stepPrefix(): String = when (mode) {
        Mode.BEFORE -> "Шаг 1 из 3: замер до."
        Mode.AFTER -> "Шаг 3 из 3: замер после."
        else -> "Измеряю, не двигайтесь."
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
                startTime = now
                if (now - lastUiUpdate > 300) {
                    lastUiUpdate = now
                    runOnUiThread {
                        if (!cameraActive) return@runOnUiThread
                        showQuality(null)
                        statusText.text = "${stepPrefix()}\nЗакройте пальцем камеру и вспышку"
                        heartView.bpmText = "--"
                        graph.setData(DoubleArray(0))
                    }
                }
                return
            }

            // Кровь затемняет палец, поэтому переворачиваем знак: удар = пик
            detector.add(now, -brightness)

            if (detector.pollBeat()) {
                runOnUiThread {
                    if (!cameraActive) return@runOnUiThread
                    heartView.beat()
                    beep()
                }
            }

            val elapsed = now - startTime
            if (elapsed >= MEASURE_MS) {
                cameraActive = false
                val bpm = detector.bpm()
                val sig = detector.signal()
                runOnUiThread { onMeasurementDone(bpm, sig) }
                return
            }

            if (now - lastUiUpdate > 100) {
                lastUiUpdate = now
                val bpm = detector.bpm()
                val sig = detector.signal()
                val quality = detector.quality()
                val left = ((MEASURE_MS - elapsed) / 1000).toInt() + 1
                runOnUiThread {
                    if (!cameraActive) return@runOnUiThread
                    graph.setData(sig)
                    showQuality(quality)
                    if (bpm > 0) heartView.bpmText = bpm.toString()
                    statusText.text = "${stepPrefix()}\nОсталось $left с"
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

    private fun onMeasurementDone(bpm: Int, sig: DoubleArray) {
        val finished = mode
        stopCamera()
        graph.setData(sig)
        qualityText.text = ""

        when (finished) {
            Mode.MEASURE -> {
                mode = Mode.IDLE
                updateButtons()
                if (bpm > 0) {
                    heartView.bpmText = bpm.toString()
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
                heartView.bpmText = bpm.toString()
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
                heartView.bpmText = bpm.toString()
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
        heartView.bpmText = "--"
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
        toneGenerator?.release()
        toneGenerator = null
    }
}
