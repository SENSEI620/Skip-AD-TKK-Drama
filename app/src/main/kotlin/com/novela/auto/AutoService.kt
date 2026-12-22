package com.novela.auto

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

object Nucleo {
    init { System.loadLibrary("novela") }
    external fun decidir(mini: IntArray, altura: Int, texto: String, agora: Long): Long
    external fun reiniciar(agora: Long)
    external fun comando(texto: String): Int
}

class AutoService : AccessibilityService() {
    private val h = Handler(Looper.getMainLooper())
    private val ocr by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val mini = IntArray(5000)
    private val ciclo: Runnable = Runnable {
        if (noTikTok()) capturar() else { Nucleo.reiniciar(agora()); agendar() }
    }

    private fun agora() = SystemClock.elapsedRealtime()
    private fun agendar() { h.removeCallbacks(ciclo); h.postDelayed(ciclo, 350) }

    companion object { @Volatile var instancia: AutoService? = null }
    override fun onServiceConnected() { instancia = this; Nucleo.reiniciar(agora()); agendar() }
    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.className?.contains("ViewPager") == true) Nucleo.reiniciar(agora())
    }
    override fun onInterrupt() {}
    override fun onDestroy() { instancia = null; h.removeCallbacks(ciclo); super.onDestroy() }

    private fun noTikTok(): Boolean {
        val p = rootInActiveWindow?.packageName?.toString() ?: return false
        return p == "com.zhiliaoapp.musically" || p == "com.ss.android.ugc.trill"
    }

    private fun capturar() {
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                val b = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                r.hardwareBuffer.close()
                if (b == null) agendar() else ler(b)
            }
            override fun onFailure(erro: Int) { agendar() }
        })
    }

    private fun ler(b: Bitmap) {
        val esc = minOf(1f, 720f / b.width)
        val menor = Bitmap.createScaledBitmap(b, (b.width * esc).toInt(), (b.height * esc).toInt(), true)
        ocr.process(InputImage.fromBitmap(menor, 0))
            .addOnSuccessListener { t ->
                if (noTikTok()) {
                    val texto = StringBuilder()
                    for (bloco in t.textBlocks) for (l in bloco.lines) {
                        val r = l.boundingBox ?: continue
                        texto.append("${(r.centerX() / esc).toInt()}\t${(r.centerY() / esc).toInt()}\t${l.text}\n")
                    }
                    Bitmap.createScaledBitmap(b, 50, 100, true).getPixels(mini, 0, 50, 0, 0, 50, 100)
                    agir(Nucleo.decidir(mini, b.height, texto.toString(), agora()))
                }
            }
            .addOnCompleteListener { agendar() }
    }

    fun comando(c: Int) {
        if (!noTikTok()) return
        if (c == 2 || c == 4) Nucleo.reiniciar(agora())
        agir(c.toLong() shl 32)
    }

    private fun agir(v: Long) {
        val x = ((v shr 16) and 0xFFFF).toFloat()
        val y = (v and 0xFFFF).toFloat()
        val w = resources.displayMetrics.widthPixels.toFloat()
        val a = resources.displayMetrics.heightPixels.toFloat()
        when ((v shr 32).toInt()) {
            1 -> gesto(x, y, x, y, 60)
            2 -> gesto(w / 2, a * 0.75f, w / 2, a * 0.25f, 200)
            3 -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            4 -> gesto(w / 2, a * 0.25f, w / 2, a * 0.75f, 200)
            5 -> gesto(w / 2, a / 2, w / 2, a / 2, 60)
        }
    }

    private fun gesto(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
        val p = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val traco = GestureDescription.StrokeDescription(p, 0, ms)
        dispatchGesture(GestureDescription.Builder().addStroke(traco).build(), null, null)
    }
}
