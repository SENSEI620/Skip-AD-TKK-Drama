package com.novela.auto

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.PowerManager
import java.text.DateFormat
import java.util.Date
import android.provider.Settings
import android.widget.*

object Cfg {
    const val ACAO = "com.novela.auto.ALTERNAR"
    fun p(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
    fun liga(c: Context, k: String) = p(c).getBoolean(k, true)
    fun pausado(c: Context) = p(c).getBoolean("pausado", false)
    fun soNovela(c: Context) = liga(c, "soNovela")
    fun limite(c: Context) = p(c).getInt("limite", 0)
    fun marcarInicio(c: Context) { p(c).edit().putLong("inicio", System.currentTimeMillis()).apply() }
    fun venceu(c: Context) = !pausado(c) && limite(c) > 0 &&
        System.currentTimeMillis() - p(c).getLong("inicio", 0) > limite(c) * 60_000L
    fun contar(c: Context, k: String) {
        val eps = k == "episodio"
        val total = if (eps) "nEps" else "nAds"
        val nome = if (eps) "passou o episódio" else "agiu num anúncio"
        p(c).edit().putInt(total, p(c).getInt(total, 0) + 1)
            .putString("ultima", nome + " às " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())).apply()
    }
    fun pausar(c: Context, v: Boolean) {
        p(c).edit().putBoolean("pausado", v).apply()
        if (v) c.stopService(Intent(c, VozService::class.java)) else marcarInicio(c)
        AutoService.instancia?.avisar()
    }
    fun alternar(c: Context): PendingIntent =
        PendingIntent.getBroadcast(c, 0, Intent(ACAO).setPackage(c.packageName), PendingIntent.FLAG_IMMUTABLE)
}

class MainActivity : Activity() {
    private lateinit var tela: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
    }

    override fun onResume() { super.onResume(); desenhar() }

    private fun botao(t: String, cor: String = "#2A2340", f: () -> Unit) {
        tela.addView(Button(this).apply {
            text = t; isAllCaps = false; textSize = 16f; setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setColor(Color.parseColor(cor)); cornerRadius = 40f }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = 24 }
            setPadding(32, 32, 32, 32)
            setOnClickListener { f() }
        })
    }

    private fun texto(t: String, tam: Float = 15f, cor: String = "#B8B0D0") {
        tela.addView(TextView(this).apply {
            text = t; textSize = tam; setTextColor(Color.parseColor(cor)); setPadding(0, 32, 0, 8)
        })
    }

    private fun chave(t: String, k: String) {
        tela.addView(Switch(this).apply {
            text = t; textSize = 16f; setTextColor(Color.WHITE); setPadding(0, 24, 0, 24)
            isChecked = Cfg.liga(this@MainActivity, k)
            setOnCheckedChangeListener { _, v -> Cfg.p(this@MainActivity).edit().putBoolean(k, v).apply() }
        })
    }

    private fun desenhar() {
        tela = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 96, 48, 48) }
        val off = Cfg.pausado(this)
        val servico = AutoService.instancia != null
        texto("Novela Auto", 30f, "#FFFFFF")
        if (!servico) {
            texto("⚠ Acessibilidade desligada: o app não faz nada", 17f, "#FFB020")
            botao("Ligar Acessibilidade", "#FE2C55") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        } else {
            texto(if (off) "⏸ Pausado" else "▶ Funcionando", 18f, if (off) "#FFB020" else "#25F4EE")
            botao(if (off) "Retomar" else "Pausar tudo", "#FE2C55") { Cfg.pausar(this, !off); desenhar() }
        }
        if (!getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
            texto("⚠ A economia de bateria pode encerrar o app", 15f, "#FFB020")
            botao("Ajustar bateria") { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
        texto("O QUE FAZER")
        chave("Passar ao fim do episódio", "episodio")
        chave("Tocar em Pular / Fechar do anúncio", "botoes")
        chave("Passar anúncio sem tempo", "semTempo")
        chave("Agir só em novelas", "soNovela")
        val min = Cfg.limite(this)
        botao("Pausar sozinho: " + if (min == 0) "nunca" else "após $min min") {
            val novo = when (min) { 0 -> 30; 30 -> 60; 60 -> 120; else -> 0 }
            Cfg.p(this).edit().putInt("limite", novo).apply()
            Cfg.marcarInicio(this); desenhar()
        }
        botao("Comandos de voz: " + if (VozService.ligado) "ligados" else "desligados") {
            if (VozService.ligado) {
                stopService(Intent(this, VozService::class.java)); VozService.ligado = false; desenhar()
            } else ligarVoz()
        }
        val p = Cfg.p(this)
        texto("Episódios passados: ${p.getInt("nEps", 0)}\nAções em anúncios: ${p.getInt("nAds", 0)}\nÚltima ação: ${p.getString("ultima", "nenhuma")}")
        botao("Abrir TikTok", "#107C78") {
            val i = packageManager.getLaunchIntentForPackage("com.zhiliaoapp.musically")
                ?: packageManager.getLaunchIntentForPackage("com.ss.android.ugc.trill")
            if (i != null) startActivity(i)
            else Toast.makeText(this, "TikTok não encontrado", Toast.LENGTH_SHORT).show()
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0816")); isFillViewport = true; addView(tela)
        })
    }

    private fun ligarVoz() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        Cfg.pausar(this, false)
        startForegroundService(Intent(this, VozService::class.java))
        VozService.ligado = true
        desenhar()
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(c, p, r)
        if (c == 1 && r.firstOrNull() == PackageManager.PERMISSION_GRANTED) ligarVoz()
        AutoService.instancia?.avisar()
    }
}
