package com.example.pulse

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.util.Size
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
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

    companion object {
        private const val MEASURE_MS = 20_000L
        private const val REQ_CAMERA = 1
    }

    private lateinit var bpmText: TextView
    private lateinit var statusText: TextView
    private lateinit var startButton: Button
    private lateinit var graph: PulseGraphView
    private lateinit var previewView: PreviewView

    private val analyzerExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private val detector = PulseDetector()

    @Volatile private var measuring = false
    @Volatile private var startTime = 0L
    private var lastUiUpdate = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.rgb(18, 18, 22))
            setPadding(dp(20), dp(32), dp(20), dp(20))
        }

        val title = TextView(this).apply {
            text = "Пульсометр"
            textSize = 26f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(title)

        previewView = PreviewView(this)
        root.addView(previewView, LinearLayout.LayoutParams(dp(110), dp(110)).apply {
            topMargin = dp(20)
        })

        bpmText = TextView(this).apply {
            text = "--"
            textSize = 72f
            setTextColor(Color.rgb(255, 80, 90))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        root.addView(bpmText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) })

        val unit = TextView(this).apply {
            text = "ударов в минуту"
            textSize = 16f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }
        root.addView(unit)

        graph = PulseGraphView(this)
        root.addView(graph, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(140)
        ).apply { topMargin = dp(20) })

        statusText = TextView(this).apply {
            text = "Нажмите «Начать», затем закройте пальцем заднюю камеру и вспышку"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        root.addView(statusText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) })

        startButton = Button(this).apply {
            text = "Начать"
            textSize = 18f
            setOnClickListener { onStartClicked() }
        }
        root.addView(startButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(56)
        ).apply { topMargin = dp(20) })

        val note = TextView(this).apply {
            text = "Не медицинский прибор. Результат примерный."
            textSize = 12f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
        }
        root.addView(note, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) })

        setContentView(root)
    }

    private fun onStartClicked() {
        if (measuring) {
            stopMeasurement()
            statusText.text = "Измерение остановлено"
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startMeasurement()
        } else {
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
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startMeasurement()
            } else {
                statusText.text = "Без доступа к камере пульс не измерить"
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun startMeasurement() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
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
                statusText.text = "Не удалось открыть камеру: ${e.message}"
                return@addListener
            }

            detector.reset()
            startTime = SystemClock.elapsedRealtime()
            measuring = true
            startButton.text = "Стоп"
            bpmText.text = "--"
            graph.setData(DoubleArray(0))
            statusText.text = "Плотно, но без нажима, закройте пальцем камеру и вспышку"
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopMeasurement() {
        measuring = false
        try {
            camera?.cameraControl?.enableTorch(false)
        } catch (_: Exception) {
        }
        cameraProvider?.unbindAll()
        camera = null
        startButton.text = "Начать"
    }

    private fun analyze(image: ImageProxy) {
        try {
            if (!measuring) return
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
                        if (measuring) {
                            statusText.text = "Палец не обнаружен. Закройте камеру и вспышку"
                            bpmText.text = "--"
                            graph.setData(DoubleArray(0))
                        }
                    }
                }
                return
            }

            // Кровь затемняет палец, поэтому переворачиваем знак: удар = пик
            detector.add(now, -brightness)
            val elapsed = now - startTime

            if (elapsed >= MEASURE_MS) {
                measuring = false
                val bpm = detector.bpm()
                val sig = detector.signal()
                runOnUiThread { finishMeasurement(bpm, sig) }
                return
            }

            if (now - lastUiUpdate > 100) {
                lastUiUpdate = now
                val bpm = detector.bpm()
                val sig = detector.signal()
                val left = ((MEASURE_MS - elapsed) / 1000).toInt() + 1
                runOnUiThread {
                    if (!measuring) return@runOnUiThread
                    graph.setData(sig)
                    if (bpm > 0) bpmText.text = bpm.toString()
                    statusText.text = "Измеряю… не двигайтесь. Осталось $left с"
                }
            }
        } finally {
            image.close()
        }
    }

    private fun finishMeasurement(bpm: Int, sig: DoubleArray) {
        stopMeasurement()
        graph.setData(sig)
        if (bpm > 0) {
            bpmText.text = bpm.toString()
            statusText.text = "Готово! Ваш пульс: $bpm уд/мин"
        } else {
            bpmText.text = "--"
            statusText.text = "Не получилось. Держите палец неподвижно и попробуйте ещё раз"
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

    override fun onPause() {
        super.onPause()
        if (measuring) {
            stopMeasurement()
            statusText.text = "Измерение остановлено"
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        analyzerExecutor.shutdown()
    }
}
