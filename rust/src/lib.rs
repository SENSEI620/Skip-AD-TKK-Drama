use jni::objects::{JIntArray, JObject, JString};
use jni::sys::{jint, jlong};
use jni::JNIEnv;
use std::sync::Mutex;

const NADA: (i64, i32, i32) = (0, 0, 0);

struct Estado { inicio: i64, ultima: i64, ultimo_ad: i64, mudou: bool, comeco: Vec<[u8; 256]>, contagem_desde: i64, novela_em: i64 }

static ESTADO: Mutex<Estado> = Mutex::new(Estado {
    inicio: 0, ultima: 0, ultimo_ad: -100_000, mudou: false, comeco: Vec::new(), contagem_desde: 0, novela_em: -100_000,
});

fn numero(s: &str) -> bool {
    (1..=2).contains(&s.len()) && s.bytes().all(|c| c.is_ascii_digit())
}

fn temporizador(s: &str, topo: bool) -> bool {
    let frase = ["recompensa em ", "pular em ", "fechar em "].iter().any(|f| {
        s.split(f).nth(1).is_some_and(|r| r.starts_with(|c: char| c.is_ascii_digit()))
    });
    let p: Vec<&str> = s.split_whitespace().collect();
    frase || (topo && (numero(s)
        || p.iter().any(|t| t.strip_suffix('s').is_some_and(numero))
        || p.windows(2).any(|d| numero(d[0]) && d[1] == "s")))
}

// "Episódio 3", "EP 12", "EP.4": sinal de que é novela
fn marca_novela(s: &str) -> bool {
    let num = |t: &str| !t.is_empty() && t.bytes().all(|c| c.is_ascii_digit());
    let p: Vec<&str> = s.split(|c: char| !c.is_alphanumeric()).filter(|t| !t.is_empty()).collect();
    s.contains("episódio") || s.contains("episodio")
        || p.iter().any(|t| t.strip_prefix("ep").is_some_and(num))
        || p.windows(2).any(|d| d[0] == "ep" && num(d[1]))
}

fn rosa(px: &[i32]) -> bool {
    let linhas: Vec<bool> = px.chunks(50).skip(50).map(|l| {
        l.iter().filter(|&&c| {
            let (r, g, b) = ((c >> 16) & 255, (c >> 8) & 255, c & 255);
            r > 220 && g < 90 && b > 50 && b < 130
        }).count() > 20
    }).collect();
    linhas.windows(2).any(|d| d[0] && d[1])
}

impl Estado {
    fn reiniciar(&mut self, agora: i64) {
        self.comeco.clear();
        self.mudou = false;
        self.inicio = agora;
    }

    // O vídeo repete: se a imagem do começo voltar, o episódio acabou
    fn acabou(&mut self, px: &[i32], agora: i64) -> bool {
        let mut q = [0u8; 256];
        for (i, v) in q.iter_mut().enumerate() {
            let c = px[(17 + i / 16 * 3) * 50 + 2 + i % 16 * 3];
            *v = ((((c >> 16) & 255) + ((c >> 8) & 255) + (c & 255)) / 3) as u8;
        }
        let t = agora - self.inicio;
        if t > 240_000 { self.reiniciar(agora); return false; }
        if t < 1000 { return false; }
        if self.comeco.len() < 8 { self.comeco.push(q); return false; }
        let menor = self.comeco.iter()
            .map(|c| c.iter().zip(&q).map(|(a, b)| a.abs_diff(*b) as u32).sum::<u32>() / 256)
            .min().unwrap_or(255);
        if menor > 30 { self.mudou = true; }
        self.mudou && t > 30_000 && menor < 8
    }

    fn decidir(&mut self, px: &[i32], altura: i32, texto: &str, agora: i64, so_novela: bool) -> (i64, i32, i32) {
        let (mut ad, mut contagem, mut feed, mut cta, mut ganhou) = (false, false, false, false, false);
        let (mut pular, mut fechar) = (None, None);
        for linha in texto.lines() {
            let mut p = linha.splitn(3, '\t');
            let (Some(x), Some(y), Some(s)) = (p.next(), p.next(), p.next()) else { continue };
            let (Ok(x), Ok(y)) = (x.parse::<i32>(), y.parse::<i32>()) else { continue };
            if y < altura / 25 { continue; } // barra de status
            let s = s.trim().to_lowercase();
            let topo = y < altura * 22 / 100;
            let comeca = |l: &[&str], sobra: usize| l.iter().any(|i| s.starts_with(i) && s.len() <= i.len() + sobra);
            ganhou |= s.contains("recompensa concedida") || s.contains("recompensa recebida");
            ad |= ganhou || s == "ad" || s.contains("recompensa em")
                || comeca(&["publicidade", "anúncio", "anuncio", "patrocinado", "sponsored"], 25);
            contagem |= temporizador(&s, topo);
            if marca_novela(&s) { self.novela_em = agora; }
            let limpo = s.trim_end_matches(['>', '»', '|', ' ']);
            if ["pular", "pular anúncio", "pular anuncio", "skip", "skip ad"].contains(&limpo) { pular = Some((x, y)); }
            if s == "fechar" || s == "close" || (topo && (s == "x" || s == "×")) { fechar = Some((x, y)); }
            cta |= comeca(&["saiba mais", "baixar", "instalar", "comprar", "jogar"], 12);
            feed |= ["para você", "para voce", "início", "inicio", "amigos", "perfil"].iter().any(|i| s.contains(i));
        }
        ad |= cta && rosa(px);
        if ad { self.ultimo_ad = agora; }
        // um número parado no canto não pode travar o app para sempre
        if !contagem { self.contagem_desde = 0; }
        else if self.contagem_desde == 0 { self.contagem_desde = agora; }
        else if agora - self.contagem_desde > 45_000 { contagem = false; }
        if so_novela && agora - self.novela_em > 90_000 { return NADA; }
        if agora - self.ultima < 2000 { return NADA; }

        let acao = if let (Some((x, y)), false) = (pular, contagem) {
            (1, x, y)
        } else if ad || agora - self.ultimo_ad < 8000 {
            match fechar {
                _ if contagem => NADA, // espera o temporizador
                Some((x, y)) => (1, x, y),
                None if ganhou => (3, 0, 0),
                None if ad && feed => (2, 0, 0), // anúncio sem tempo
                None => NADA,
            }
        } else if self.acabou(px, agora) {
            (6, 0, 0) // fim do episódio
        } else {
            NADA
        };
        if acao.0 != 0 { self.ultima = agora; }
        if acao.0 == 2 || acao.0 == 6 { self.reiniciar(agora); }
        acao
    }
}

#[no_mangle]
pub extern "system" fn Java_com_novela_auto_Nucleo_reiniciar(_: JNIEnv, _: JObject, agora: jlong) {
    if let Ok(mut e) = ESTADO.lock() { e.reiniciar(agora); }
}

#[no_mangle]
pub extern "system" fn Java_com_novela_auto_Nucleo_decidir(
    mut env: JNIEnv, _: JObject, mini: JIntArray, altura: jint, texto: JString, agora: jlong, so_novela: jni::sys::jboolean,
) -> jlong {
    let mut px = [0i32; 5000];
    if env.get_int_array_region(&mini, 0, &mut px).is_err() { return 0; }
    let texto: String = match env.get_string(&texto) { Ok(s) => s.into(), Err(_) => return 0 };
    let Ok(mut e) = ESTADO.lock() else { return 0 };
    let (a, x, y) = e.decidir(&px, altura, &texto, agora, so_novela != 0);
    (a << 32) | ((x as i64) << 16) | y as i64
}

// ---- Comandos de voz: 2 = próximo, 4 = anterior, 5 = pausar/continuar ----
fn sem_acento(s: &str) -> String {
    s.to_lowercase().chars().map(|c| match c {
        'á' | 'à' | 'â' | 'ã' => 'a', 'é' | 'ê' => 'e', 'í' => 'i',
        'ó' | 'ô' | 'õ' => 'o', 'ú' => 'u', 'ç' => 'c', _ => c,
    }).collect()
}

fn comando(texto: &str) -> i32 {
    let s = sem_acento(texto);
    let p: Vec<&str> = s.split_whitespace().collect();
    if p.is_empty() || p.len() > 5 { return 0; } // frases longas são diálogo da novela
    let tem = |l: &[&str]| p.iter().any(|w| l.contains(w));
    if tem(&["baixo", "voltar", "volta", "anterior", "descer", "desce"]) { 4 }
    else if tem(&["cima", "pular", "pula", "passa", "passar", "proximo", "proxima", "avancar", "subir", "sobe"]) { 2 }
    else if tem(&["pausar", "pausa", "pause", "play", "continuar", "continua"]) { 5 }
    else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_com_novela_auto_Nucleo_comando(mut env: JNIEnv, _: JObject, texto: JString) -> jint {
    match env.get_string(&texto) { Ok(s) => comando(&String::from(s)), Err(_) => 0 }
}
