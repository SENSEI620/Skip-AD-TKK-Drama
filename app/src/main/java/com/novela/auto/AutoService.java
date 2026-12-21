package com.novela.auto;

import android.accessibilityservice.*;
import android.graphics.*;
import android.os.*;
import android.view.Display;
import android.view.accessibility.*;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.*;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.util.*;

public class AutoService extends AccessibilityService {
    final Handler h = new Handler(Looper.getMainLooper());
    TextRecognizer ocr;
    final List<int[]> comeco = new ArrayList<>();
    long inicio, ultima, ultimoAd = -100000;
    boolean mudou;

    final Runnable ciclo = new Runnable() {
        public void run() {
            if (noTikTok()) capturar();
            else reiniciar();
            h.postDelayed(this, 1100);
        }
    };

    @Override protected void onServiceConnected() {
        ocr = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        reiniciar();
        h.post(ciclo);
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (String.valueOf(e.getClassName()).contains("ViewPager")) reiniciar();
    }
    @Override public void onInterrupt() { }
    @Override public void onDestroy() { h.removeCallbacks(ciclo); super.onDestroy(); }

    long agora() { return SystemClock.elapsedRealtime(); }
    void reiniciar() { comeco.clear(); mudou = false; inicio = agora(); }

    boolean noTikTok() {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r == null) return false;
        String p = String.valueOf(r.getPackageName());
        return p.equals("com.zhiliaoapp.musically") || p.equals("com.ss.android.ugc.trill");
    }

    void capturar() {
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
            public void onSuccess(ScreenshotResult r) {
                Bitmap hw = Bitmap.wrapHardwareBuffer(r.getHardwareBuffer(), r.getColorSpace());
                if (hw == null) return;
                Bitmap b = hw.copy(Bitmap.Config.ARGB_8888, false);
                r.getHardwareBuffer().close();
                ocr.process(InputImage.fromBitmap(b, 0))
                   .addOnSuccessListener(t -> { if (noTikTok()) decidir(b, t); });
            }
            public void onFailure(int erro) { }
        });
    }

    void decidir(Bitmap b, Text texto) {
        int w = b.getWidth(), alt = b.getHeight();
        boolean anuncio = false, contagem = false, feed = false, cta = false, ganhou = false;
        Rect pular = null, fechar = null;
        for (Text.TextBlock bloco : texto.getTextBlocks())
            for (Text.Line linha : bloco.getLines()) {
                String s = linha.getText().toLowerCase().trim();
                Rect r = linha.getBoundingBox();
                if (r == null || r.centerY() < alt * 0.04) continue; // barra de status
                boolean topo = r.centerY() < alt * 0.22;
                if (s.matches("(publicidade|an[úu]ncio|patrocinado|sponsored|ad)\\b.{0,25}")) anuncio = true;
                if (s.matches(".*recompensa (em|concedida|recebida).*")) anuncio = true;
                if (s.matches(".*recompensa (concedida|recebida).*")) ganhou = true;
                if ((topo && s.matches("\\d{1,2} ?s?")) || s.matches(".*(recompensa|pular|fechar) em \\d+.*")
                        || (topo && s.matches(".*\\b\\d{1,2} ?s\\b.*"))) contagem = true;
                if (s.matches("(pular|pular an[úu]ncio|skip|skip ad)( ?[>»|])?")) pular = r;
                if (s.matches("fechar|close") || (topo && s.matches("[x×]"))) fechar = r;
                if (s.matches("(saiba mais|baixar|instalar|comprar|jogar).{0,12}")) cta = true;
                if (s.matches(".*(para voc[êe]|in[íi]cio|amigos|perfil).*")) feed = true;
            }
        if (cta && botaoRosa(b)) anuncio = true;
        if (anuncio) ultimoAd = agora();
        if (agora() - ultima < 2500) return;

        if (pular != null && !contagem) { tocar(pular); return; }
        if (anuncio || agora() - ultimoAd < 8000) {
            if (contagem) return;                    // espera o temporizador
            if (fechar != null) tocar(fechar);
            else if (ganhou) { performGlobalAction(GLOBAL_ACTION_BACK); ultima = agora(); }
            else if (anuncio && feed) passar();      // anúncio sem tempo
            return;
        }
        if (acabou(b)) passar();
    }

    // Botão rosa largo (#FE2C55) na metade de baixo
    boolean botaoRosa(Bitmap b) {
        for (int y = b.getHeight() / 2; y < b.getHeight(); y += 8) {
            int rosa = 0;
            for (int i = 0; i < 50; i++) {
                int c = b.getPixel(i * b.getWidth() / 50, y);
                if (Color.red(c) > 220 && Color.green(c) < 90 && Color.blue(c) > 50 && Color.blue(c) < 130) rosa++;
            }
            if (rosa > 20) return true;
        }
        return false;
    }

    // O TikTok repete o vídeo: se a imagem do começo voltar, o episódio acabou
    boolean acabou(Bitmap b) {
        int[] q = new int[256];
        for (int i = 0; i < 256; i++) {
            int c = b.getPixel(b.getWidth() * (2 * (i % 16) + 1) / 40, b.getHeight() / 6 + b.getHeight() * (i / 16) / 28);
            q[i] = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3;
        }
        long t = agora() - inicio;
        if (t > 240000) { reiniciar(); return false; }
        if (t < 1000) return false;
        if (comeco.size() < 4) { comeco.add(q); return false; }
        int menor = 255;
        for (int[] c : comeco) {
            int soma = 0;
            for (int i = 0; i < 256; i++) soma += Math.abs(c[i] - q[i]);
            menor = Math.min(menor, soma / 256);
        }
        if (menor > 30) mudou = true;
        return mudou && t > 30000 && menor < 8;
    }

    void gesto(float x1, float y1, float x2, float y2, int ms) {
        Path p = new Path();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(), null, null);
        ultima = agora();
    }
    void tocar(Rect r) { gesto(r.centerX(), r.centerY(), r.centerX(), r.centerY(), 60); }
    void passar() {
        float w = getResources().getDisplayMetrics().widthPixels, a = getResources().getDisplayMetrics().heightPixels;
        gesto(w / 2, a * 0.75f, w / 2, a * 0.25f, 250);
        reiniciar();
    }
}
