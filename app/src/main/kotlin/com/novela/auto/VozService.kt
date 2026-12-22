package com.novela.auto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class VozService : Service() {
    companion object { var ligado = false }
    private val h = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var nuvem = false
    private var ultimo = 0L
    private val pedido = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    }

    private val ouvinte = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(t: Int, b: Bundle?) {}
        override fun onPartialResults(b: Bundle?) { if (tratar(b)) { rec?.cancel(); ouvir(400) } }
        override fun onResults(b: Bundle?) { tratar(b); ouvir(300) }
        override fun onError(e: Int) {
            when (e) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> stopSelf()
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                    if (nuvem) ouvir(3000) else { criar(true); ouvir(500) }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> { rec?.cancel(); ouvir(1000) }
                else -> ouvir(300)
            }
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("voz", "Comandos de voz", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "voz")
            .setContentTitle("Novela Auto ouvindo")
            .setContentText("Diga: pular, voltar ou pausar")
            .setContentIntent(Cfg.alternar(this))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        ligado = true
        if (rec == null) criar(false)
        ouvir(0)
        return START_STICKY
    }

    override fun onDestroy() { ligado = false; h.removeCallbacksAndMessages(null); rec?.destroy(); super.onDestroy() }

    private fun criar(usarNuvem: Boolean) {
        nuvem = usarNuvem
        rec?.destroy()
        rec = if (!usarNuvem && Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
            SpeechRecognizer.createOnDeviceSpeechRecognizer(this) else SpeechRecognizer.createSpeechRecognizer(this)
        rec?.setRecognitionListener(ouvinte)
    }

    private fun ouvir(ms: Long) {
        h.removeCallbacksAndMessages(null)
        h.postDelayed({ rec?.startListening(pedido) }, ms)
    }

    private fun tratar(b: Bundle?): Boolean {
        val c = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { Nucleo.comando(it) } ?: 0
        val t = SystemClock.elapsedRealtime()
        if (c == 0 || t - ultimo < 1500) return false
        ultimo = t
        AutoService.instancia?.comando(c)
        return true
    }
}
