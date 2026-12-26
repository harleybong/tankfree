//! Núcleo do Tonka.
//!
//! Cuida do modelo de preset do M-VAVE Tank-G v2 (registro de 21
//! bytes), dos quadros de leitura e escrita do canal Bluetooth do
//! fabricante e do formato local de importação e exportação. A
//! escrita só monta os quadros provados nas fontes, numa lista
//! fechada: bloco de botões, chaves de bloco e LED do preset
//! atual, um preset guardado por vez, commit e seleção de preset.
//! Apagar, firmware, reparo e restauração de fábrica não existem
//! aqui. Quem chama grava com backup antes e leitura de volta.
//!
//! Fatos de protocolo reimplementados do zero a partir de fontes
//! abertas citadas em PROTOCOLO.md. Nenhum código de terceiros foi
//! copiado.

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

pub mod assets;
pub mod tuner;

pub const PRESET_LEN: usize = 21;
pub const PRESET_COUNT: usize = 36;
pub const BANK_LEN: usize = 2 + PRESET_LEN * PRESET_COUNT; // 758

pub const CMD_QUERY: u8 = 0x11;
pub const CMD_WRITE: u8 = 0x22;
pub const CMD_READ: u8 = 0x23;

/// Confirmação de escrita do pedal, byte a byte como nas capturas
/// da fonte aberta em firmware 96. Qualquer outra resposta é
/// recusa do pedal e nunca vira sucesso aqui.
pub const WRITE_ACK: [u8; 8] = [0x00, 0x59, 0x00, 0x01, 0x00, 0x00, 0x00, 0xFF];

/// Preset no formato cru do pedal, 21 bytes. Os nomes dos campos
/// seguem o mapa de bytes documentado nas fontes abertas.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct Preset {
    pub amp_on: u8,
    pub mod_on: u8,
    pub delay_on: u8,
    pub reverb_on: u8,
    pub noise_gate: u8,
    pub amp_type: u8,
    pub gain: u8,
    pub treble: u8,
    pub middle: u8,
    pub bass: u8,
    pub volume: u8,
    pub mod_fx: u8,
    pub mod_speed: u8,
    pub delay_mix: u8,
    pub delay_time: u8,
    pub reverb_decay: u8,
    pub reverb_mix: u8,
    pub ir_cab: u8,
    pub led: [u8; 3],
}

impl Preset {
    pub fn from_bytes(b: &[u8]) -> Result<Self, String> {
        if b.len() != PRESET_LEN {
            return Err(format!(
                "preset precisa de {PRESET_LEN} bytes, vieram {}",
                b.len()
            ));
        }
        let p = Preset {
            amp_on: b[0],
            mod_on: b[1],
            delay_on: b[2],
            reverb_on: b[3],
            noise_gate: b[4],
            amp_type: b[5],
            gain: b[6],
            treble: b[7],
            middle: b[8],
            bass: b[9],
            volume: b[10],
            mod_fx: b[11],
            mod_speed: b[12],
            delay_mix: b[13],
            delay_time: b[14],
            reverb_decay: b[15],
            reverb_mix: b[16],
            ir_cab: b[17],
            led: [b[18], b[19], b[20]],
        };
        p.validate()?;
        Ok(p)
    }

    pub fn to_bytes(&self) -> [u8; PRESET_LEN] {
        [
            self.amp_on,
            self.mod_on,
            self.delay_on,
            self.reverb_on,
            self.noise_gate,
            self.amp_type,
            self.gain,
            self.treble,
            self.middle,
            self.bass,
            self.volume,
            self.mod_fx,
            self.mod_speed,
            self.delay_mix,
            self.delay_time,
            self.reverb_decay,
            self.reverb_mix,
            self.ir_cab,
            self.led[0],
            self.led[1],
            self.led[2],
        ]
    }

    pub fn validate(&self) -> Result<(), String> {
        for (nome, v) in [
            ("amp_on", self.amp_on),
            ("mod_on", self.mod_on),
            ("delay_on", self.delay_on),
            ("reverb_on", self.reverb_on),
        ] {
            if v > 1 {
                return Err(format!("{nome} precisa ser 0 ou 1, veio {v}"));
            }
        }
        if self.amp_type > 8 {
            return Err(format!("amp_type fora de 0 a 8: {}", self.amp_type));
        }
        if self.ir_cab > 8 {
            return Err(format!("ir_cab fora de 0 a 8: {}", self.ir_cab));
        }
        for (nome, v) in [
            ("noise_gate", self.noise_gate),
            ("gain", self.gain),
            ("treble", self.treble),
            ("middle", self.middle),
            ("bass", self.bass),
            ("volume", self.volume),
            ("mod_fx", self.mod_fx),
            ("mod_speed", self.mod_speed),
            ("delay_mix", self.delay_mix),
            ("delay_time", self.delay_time),
            ("reverb_decay", self.reverb_decay),
            ("reverb_mix", self.reverb_mix),
        ] {
            if v > 127 {
                return Err(format!("{nome} fora de 0 a 127: {v}"));
            }
        }
        Ok(())
    }

    /// Preset de demonstração da prévia aprovada, só para a tela
    /// inicial antes de qualquer leitura real do pedal.
    pub fn demo() -> Self {
        Preset {
            amp_on: 1,
            mod_on: 1,
            delay_on: 1,
            reverb_on: 1,
            noise_gate: 15,
            amp_type: 2,
            gain: 45,
            treble: 60,
            middle: 55,
            bass: 50,
            volume: 55,
            mod_fx: 20,
            mod_speed: 35,
            delay_mix: 25,
            delay_time: 40,
            reverb_decay: 20,
            reverb_mix: 35,
            ir_cab: 2,
            led: [0xF5, 0x9E, 0x0B],
        }
    }
}

/// Nomes dos amps por posição, manual que acompanha o pedal de
/// firmware 96, como documentado na fonte aberta. Confiança
/// documentada, não conferida ouvindo posição por posição no
/// pedal, por isso a tela mostra número e nome juntos.
pub fn amp_name(raw: u8) -> Option<&'static str> {
    Some(match raw {
        0 => "UWE-Twins 335",
        1 => "Archetype_C_W",
        2 => "TH-Mars VM410",
        3 => "Friedman 100",
        4 => "Brit Plex 50",
        5 => "Mars FD Hundred",
        6 => "Pea V 534",
        7 => "Diesel_Hagan_6",
        8 => "EVH 5150 III 100S EL34",
        _ => return None,
    })
}

/// Nomes dos cabs de fábrica por slot, mesmo manual do firmware
/// 96. Slot 0 é cab desligado. Um slot com IR importado mantém
/// o número, mas não necessariamente este nome.
pub fn cab_name(raw: u8) -> Option<&'static str> {
    Some(match raw {
        0 => "desligado",
        1 => "VHT Deliverance 4x12",
        2 => "Sperimental 4x12",
        3 => "Electrovoice 2x10",
        4 => "Mesa Boogie 4x12",
        5 => "Fender Champ 1x8",
        6 => "Fender Pr Junior 1x10",
        7 => "Marshall 1960V30 4x12",
        8 => "Diezel V30 4x12",
        _ => return None,
    })
}

/// Rótulo de um byte com três zonas de tipo (mod, delay e reverb).
/// A divisão em blocos de 44 com posições 1 a 40 e zona morta no
/// fim de cada bloco foi observada nas fontes abertas; os nomes
/// das zonas vêm do manual citado por elas.
pub fn typed_label(field: &str, raw: u8) -> String {
    let names: [&str; 3] = match field {
        "mod_fx" => ["chorus", "phaser", "tremolo"],
        "delay_mix" => ["analog", "tape", "dual"],
        "reverb_decay" => ["room", "spring", "cloud"],
        _ => return raw.to_string(),
    };
    let zone = (raw / 44).min(2) as usize;
    let pos = raw % 44;
    if pos >= 40 && zone < 2 {
        format!("{} (zona morta)", names[zone])
    } else {
        format!("{} {}", names[zone], pos + 1)
    }
}

fn checksum(body: &[u8]) -> u8 {
    let sum: u32 = body.iter().map(|b| *b as u32).sum();
    !(sum as u8)
}

fn frame(cmd: u8, body: &[u8]) -> Vec<u8> {
    let n = body.len() as u32;
    let mut out = vec![
        0x00,
        0x59,
        cmd,
        (n & 0xFF) as u8,
        ((n >> 8) & 0xFF) as u8,
        ((n >> 16) & 0xFF) as u8,
    ];
    out.extend_from_slice(body);
    out.push(checksum(body));
    out
}

/// Consulta de nome e versão. Pedido provado nas fontes abertas:
/// a resposta traz texto como TANK-Gv2_096 com zeros no fim.
pub fn frame_query() -> Vec<u8> {
    frame(CMD_QUERY, &[])
}

/// Leituras permitidas. Qualquer outro endereço, tipo ou tamanho
/// é recusado aqui, antes de chegar ao Bluetooth.
fn read_allowed(tipo: u8, addr: u32, len: u32) -> bool {
    match (tipo, addr, len) {
        (5, 0xD000_0000, 32) => true,  // bloco de informações do aparelho
        (4, 0x2000_0000, 4) => true,   // bloco global: banco, slot, modo
        (4, 0x1000_0000, 21) => true,  // preset atual
        (4, 0xD000_0000, 1) => true,   // byte de estado
        (4, 0x0000_0000, 2) => true,   // cabeçalho da imagem guardada
        (4, 0x0000_0000, 758) => true, // imagem dos 36 presets guardados
        (4, a, 21) if a >= 2 && (a - 2) % 21 == 0 && (a - 2) / 21 < 36 => true,
        _ => false,
    }
}

pub fn frame_read(tipo: u8, addr: u32, len: u32) -> Result<Vec<u8>, String> {
    if !read_allowed(tipo, addr, len) {
        return Err(format!(
            "leitura fora da lista permitida: tipo {tipo}, endereço {addr:#010x}, {len} bytes"
        ));
    }
    let mut body = Vec::with_capacity(8);
    body.push(tipo);
    body.extend_from_slice(&addr.to_le_bytes());
    body.extend_from_slice(&len.to_le_bytes()[..3]);
    Ok(frame(CMD_READ, &body))
}

/// Quadro de escrita de memória, comando 0x22, tipo 4, mesmo
/// formato da leitura com os dados depois do prefixo de 8 bytes.
/// Só as funções abaixo chamam isto, cada uma com endereço e
/// tamanho fixos da lista provada. Não há escrita genérica.
fn frame_write(addr: u32, data: &[u8]) -> Vec<u8> {
    let mut body = Vec::with_capacity(8 + data.len());
    body.push(4);
    body.extend_from_slice(&addr.to_le_bytes());
    body.extend_from_slice(&(data.len() as u32).to_le_bytes()[..3]);
    body.extend_from_slice(data);
    frame(CMD_WRITE, &body)
}

fn check_slot(slot: u32) -> Result<usize, String> {
    if slot as usize >= PRESET_COUNT {
        return Err(format!("slot fora de 0 a 35: {slot}"));
    }
    Ok(slot as usize)
}

/// Bloco de botões do preset atual, bytes 4 a 17 em 0x10000004.
/// É a escrita volátil que o app original faz ao mover um botão:
/// muda o som na hora, sem gravar no slot e sem commit.
pub fn frame_write_knob_block(preset: &[u8]) -> Result<Vec<u8>, String> {
    let p = Preset::from_bytes(preset)?;
    Ok(frame_write(0x1000_0004, &p.to_bytes()[4..18]))
}

/// Chave de bloco do preset atual, 0 amp, 1 mod, 2 delay e
/// 3 reverb, um byte em 0x10000000 mais o índice. Volátil.
pub fn frame_write_switch(index: u32, on: bool) -> Result<Vec<u8>, String> {
    if index > 3 {
        return Err(format!("chave de bloco fora de 0 a 3: {index}"));
    }
    Ok(frame_write(0x1000_0000 + index, &[if on { 1 } else { 0 }]))
}

/// Cor do LED do preset atual, bytes 18 a 20 em 0x10000012.
/// Volátil, usada para desfazer uma edição ao vivo por completo.
pub fn frame_write_led(preset: &[u8]) -> Result<Vec<u8>, String> {
    let p = Preset::from_bytes(preset)?;
    Ok(frame_write(0x1000_0012, &p.led))
}

/// Um preset guardado, 21 bytes em 2 mais 21 vezes o slot.
/// Persistente só depois do commit, na sequência do original:
/// gravar o slot, ler de volta, esperar, commit, esperar,
/// selecionar o preset e conferir o preset atual.
pub fn frame_write_stored_slot(slot: u32, preset: &[u8]) -> Result<Vec<u8>, String> {
    let slot = check_slot(slot)?;
    let p = Preset::from_bytes(preset)?;
    Ok(frame_write((2 + PRESET_LEN * slot) as u32, &p.to_bytes()))
}

/// Commit da área guardada: escrita vazia em 0xF0000000, o
/// quadro exato documentado nas fontes. Só entra depois de um
/// slot gravado e lido de volta igual.
pub fn frame_write_commit() -> Vec<u8> {
    frame_write(0xF000_0000, &[])
}

/// Selecionar preset no pedal: um byte 01 em 0xE0000000 mais o
/// slot. Depois o preset atual é relido para confirmar.
pub fn frame_write_select(slot: u32) -> Result<Vec<u8>, String> {
    let slot = check_slot(slot)?;
    Ok(frame_write(0xE000_0000 + slot as u32, &[1]))
}

/// Bypass geral do preset carregado: um byte 01 em
/// 0xE1000000 mais o slot carregado. Confirmado em duas sessões
/// de pedal real firmware 96 na fonte aberta, com o buffer
/// lendo zeros e o slot global em ff depois. Sair do bypass é
/// selecionar o preset de novo, o quadro já provado de seleção.
pub fn frame_write_bypass(slot: u32) -> Result<Vec<u8>, String> {
    let slot = check_slot(slot)?;
    Ok(frame_write(0xE100_0000 + slot as u32, &[1]))
}

/// Loopback da gravação USB e Bluetooth: um byte em
/// 0xD0000000, 01 ligado e 00 desligado, mesmo endereço do byte
/// de estado lido na conexão. Confirmado nos dois sentidos em
/// pedal real firmware 96 na fonte aberta, sem commit, e o
/// estado se mantém desligando e ligando o pedal.
pub fn frame_write_loopback(on: bool) -> Vec<u8> {
    frame_write(0xD000_0000, &[if on { 1 } else { 0 }])
}

/// A resposta de uma escrita só é sucesso se for o ACK exato.
/// Outra coisa é recusa ou resposta desconhecida do pedal.
pub fn check_write_ack(bytes: &[u8]) -> Result<(), String> {
    if bytes == WRITE_ACK {
        Ok(())
    } else {
        Err(format!(
            "o pedal não confirmou a escrita, respondeu {}",
            to_hex(bytes)
        ))
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Reply {
    pub cmd: u8,
    pub body: Vec<u8>,
}

/// Confere marcador, tamanho e soma de verificação de um quadro
/// completo vindo do pedal.
pub fn parse_frame(bytes: &[u8]) -> Result<Reply, String> {
    if bytes.len() < 7 {
        return Err(format!("quadro curto demais: {} bytes", bytes.len()));
    }
    if bytes[0] != 0x00 || bytes[1] != 0x59 {
        return Err("quadro sem o marcador esperado".into());
    }
    let n = (bytes[3] as usize) | ((bytes[4] as usize) << 8) | ((bytes[5] as usize) << 16);
    if bytes.len() != 6 + n + 1 {
        return Err(format!(
            "tamanho do quadro não bate: cabeçalho diz {n} de corpo, vieram {} bytes",
            bytes.len()
        ));
    }
    let body = &bytes[6..6 + n];
    if checksum(body) != bytes[6 + n] {
        return Err("soma de verificação do quadro não bate".into());
    }
    Ok(Reply {
        cmd: bytes[2],
        body: body.to_vec(),
    })
}

/// Junta notificações Bluetooth até fechar quadros completos,
/// usando o campo de tamanho do cabeçalho. A resposta da imagem
/// dos 36 presets passa de uma notificação.
#[derive(Default)]
pub struct Reassembler {
    buf: Vec<u8>,
}

impl Reassembler {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn feed(&mut self, chunk: &[u8]) -> Result<Vec<Reply>, String> {
        self.buf.extend_from_slice(chunk);
        let mut out = Vec::new();
        loop {
            if self.buf.len() < 6 {
                break;
            }
            if self.buf[0] != 0x00 || self.buf[1] != 0x59 {
                return Err("resposta sem o marcador esperado".into());
            }
            let n = (self.buf[3] as usize)
                | ((self.buf[4] as usize) << 8)
                | ((self.buf[5] as usize) << 16);
            let total = 6 + n + 1;
            if self.buf.len() < total {
                break;
            }
            let frame_bytes: Vec<u8> = self.buf.drain(..total).collect();
            out.push(parse_frame(&frame_bytes)?);
        }
        Ok(out)
    }
}

/// Confere a imagem dos 36 presets guardados e devolve os 36
/// registros. O cabeçalho a5 5a é o marcador documentado.
pub fn decode_bank(bytes: &[u8]) -> Result<Vec<Preset>, String> {
    if bytes.len() != BANK_LEN {
        return Err(format!(
            "imagem do banco precisa de {BANK_LEN} bytes, vieram {}",
            bytes.len()
        ));
    }
    if bytes[0] != 0xA5 || bytes[1] != 0x5A {
        return Err("imagem do banco sem o cabeçalho esperado".into());
    }
    let mut out = Vec::with_capacity(PRESET_COUNT);
    for i in 0..PRESET_COUNT {
        let start = 2 + i * PRESET_LEN;
        out.push(Preset::from_bytes(&bytes[start..start + PRESET_LEN])?);
    }
    Ok(out)
}

/// Remonta a imagem guardada a partir do cabeçalho e dos 36
/// presets lidos um a um, o caminho do backup da fonte aberta.
/// A leitura em pedaços evita depender de uma única resposta de
/// 773 bytes partida em várias notificações Bluetooth.
pub fn assemble_bank(header: &[u8], presets: &[Vec<u8>]) -> Result<Vec<u8>, String> {
    if header != [0xA5, 0x5A] {
        return Err("cabeçalho da imagem guardada inesperado".into());
    }
    if presets.len() != PRESET_COUNT {
        return Err(format!(
            "remontagem precisa de {PRESET_COUNT} presets, vieram {}",
            presets.len()
        ));
    }
    let mut out = Vec::with_capacity(BANK_LEN);
    out.extend_from_slice(header);
    for preset in presets {
        out.extend_from_slice(&Preset::from_bytes(preset)?.to_bytes());
    }
    Ok(out)
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PresetFile {
    pub formato: String,
    pub versao: u32,
    pub nome: String,
    pub bytes: Vec<u8>,
}

pub fn export_json(nome: &str, preset: &Preset) -> Result<String, String> {
    let f = PresetFile {
        formato: "tonka-preset".into(),
        versao: 1,
        nome: nome.trim().to_string(),
        bytes: preset.to_bytes().to_vec(),
    };
    serde_json::to_string_pretty(&f).map_err(|e| e.to_string())
}

/// Arquivo .tkg de um preset só: os 21 bytes crus do registro,
/// sem invólucro, como nos arquivos compartilhados do app
/// original. Validado pelo mesmo modelo de preset.
pub fn export_tkg(preset: &Preset) -> Vec<u8> {
    preset.to_bytes().to_vec()
}

pub fn import_tkg(bytes: &[u8]) -> Result<Preset, String> {
    if bytes.len() != PRESET_LEN {
        return Err(format!(
            "arquivo .tkg precisa de {PRESET_LEN} bytes, vieram {}",
            bytes.len()
        ));
    }
    Preset::from_bytes(bytes)
}

pub fn import_json(text: &str) -> Result<(String, Preset), String> {
    let f: PresetFile =
        serde_json::from_str(text).map_err(|_| "arquivo não é um preset do Tonka".to_string())?;
    // Aceita o formato antigo do TankFree para arquivos
    // exportados antes da renomeação continuarem abrindo.
    if (f.formato != "tonka-preset" && f.formato != "tankfree-preset") || f.versao != 1 {
        return Err("formato ou versão de preset não reconhecidos".into());
    }
    let preset = Preset::from_bytes(&f.bytes)?;
    let nome = if f.nome.trim().is_empty() {
        "Preset importado".to_string()
    } else {
        f.nome.trim().to_string()
    };
    Ok((nome, preset))
}

pub fn to_hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

pub fn from_hex(s: &str) -> Result<Vec<u8>, String> {
    let clean: Vec<u8> = s.bytes().filter(|b| !b.is_ascii_whitespace()).collect();
    if !clean.len().is_multiple_of(2) {
        return Err("hex com tamanho ímpar".into());
    }
    clean
        .as_chunks::<2>()
        .0
        .iter()
        .map(|pair| {
            let hi = (pair[0] as char)
                .to_digit(16)
                .ok_or_else(|| "hex inválido".to_string())?;
            let lo = (pair[1] as char)
                .to_digit(16)
                .ok_or_else(|| "hex inválido".to_string())?;
            Ok((hi * 16 + lo) as u8)
        })
        .collect()
}

fn preset_json(p: &Preset) -> Value {
    json!({
        "bytes": p.to_bytes().to_vec(),
        "amp_on": p.amp_on, "mod_on": p.mod_on,
        "delay_on": p.delay_on, "reverb_on": p.reverb_on,
        "noise_gate": p.noise_gate, "amp_type": p.amp_type,
        "gain": p.gain, "treble": p.treble, "middle": p.middle,
        "bass": p.bass, "volume": p.volume,
        "mod_fx": p.mod_fx, "mod_speed": p.mod_speed,
        "delay_mix": p.delay_mix, "delay_time": p.delay_time,
        "reverb_decay": p.reverb_decay, "reverb_mix": p.reverb_mix,
        "ir_cab": p.ir_cab, "led": p.led.to_vec(),
        "amp_label": amp_name(p.amp_type),
        "cab_label": cab_name(p.ir_cab),
        "mod_label": typed_label("mod_fx", p.mod_fx),
        "delay_label": typed_label("delay_mix", p.delay_mix),
        "reverb_label": typed_label("reverb_decay", p.reverb_decay),
    })
}

fn bytes_arg(v: &Value, key: &str) -> Result<Vec<u8>, String> {
    if let Some(hex) = v.get(key).and_then(|x| x.as_str()) {
        return from_hex(hex);
    }
    let arr = v
        .get(key)
        .and_then(|x| x.as_array())
        .ok_or_else(|| format!("faltou {key}"))?;
    arr.iter()
        .map(|x| {
            x.as_u64()
                .filter(|n| *n <= 255)
                .map(|n| n as u8)
                .ok_or_else(|| format!("byte inválido em {key}"))
        })
        .collect()
}

/// Teto de amostras por janela do afinador. A janela ideal
/// é perto de 8192 a 44,1 kHz; o teto só barra entrada
/// desproporcional vinda da fronteira JSON.
const TUNER_MAX_SAMPLES: usize = 65_536;

/// Comando tuner_detect: samples é array de números f32,
/// sample_rate em Hz, a4 a referência do Lá, tuning_mode
/// "cromatico" ou um identificador de afinação e
/// selected_string null para automática ou 0 a 5 da corda
/// grave para a aguda. Silêncio, ruído e janela curta voltam
/// detected false, nunca uma nota inventada.
fn tuner_detect_command(v: &Value) -> Result<Value, String> {
    let raw = v
        .get("samples")
        .and_then(|s| s.as_array())
        .ok_or("faltou samples, array de amostras do microfone")?;
    if raw.len() > TUNER_MAX_SAMPLES {
        return Err(format!(
            "samples passa do teto de {TUNER_MAX_SAMPLES} amostras: {}",
            raw.len()
        ));
    }
    let mut samples = Vec::with_capacity(raw.len());
    for item in raw {
        let value = item
            .as_f64()
            .filter(|n| n.is_finite())
            .ok_or("amostra do afinador precisa ser número finito")? as f32;
        if !value.is_finite() {
            return Err("amostra do afinador fora da faixa de f32".into());
        }
        samples.push(value);
    }
    let sample_rate = match v.get("sample_rate") {
        None | Some(Value::Null) => 44_100,
        Some(value) => value
            .as_u64()
            .filter(|rate| (8_000..=192_000).contains(rate))
            .ok_or("sample_rate precisa ser inteiro de 8000 a 192000")?
            as u32,
    };
    let a4 = match v.get("a4") {
        None | Some(Value::Null) => tuner::TUNER_A4_DEFAULT,
        Some(value) => tuner::effective_a4(
            value
                .as_f64()
                .ok_or("a4 precisa ser número, por exemplo 440")? as f32,
        ),
    };
    let tuning_mode = match v.get("tuning_mode") {
        None | Some(Value::Null) => "cromatico",
        Some(value) => value.as_str().ok_or("tuning_mode precisa ser texto")?,
    };
    let tuning = match tuning_mode {
        "cromatico" | "chromatic" => None,
        id => {
            Some(tuner::tuning_by_id(id).ok_or_else(|| format!("tuning_mode desconhecido: {id}"))?)
        }
    };
    let selected = match v.get("selected_string") {
        None | Some(Value::Null) => None,
        Some(value) => Some(
            value
                .as_u64()
                .filter(|index| *index <= 5)
                .ok_or("selected_string precisa ser null ou inteiro de 0 a 5")?
                as usize,
        ),
    };
    if tuning.is_none() && selected.is_some() {
        return Err("selected_string exige um tuning_mode de afinação, não o cromático".into());
    }

    let Some(reading) = tuner::detect_pitch(&samples, sample_rate, a4) else {
        return Ok(json!({
            "ok": true,
            "detected": false,
            "sample_rate": sample_rate,
            "a4": a4,
            "tuning_mode": tuning_mode,
            "reading": null,
        }));
    };
    let (note, octave) = tuner::note_name(reading.midi);
    let target = tuning.map(|tuning| {
        let assessed = tuner::assess_tuning(tuning, reading.freq_hz, selected, a4);
        json!({
            "string_index": assessed.string_index,
            "string_number": 6 - assessed.string_index,
            "selected": selected.is_some(),
            "target_midi": assessed.target_midi,
            "target_label": assessed.target_label,
            "target_freq_hz": tuner::midi_freq(assessed.target_midi, a4),
            "cents": assessed.cents,
            "in_tune": assessed.in_tune(),
        })
    });
    let display_cents = target
        .as_ref()
        .and_then(|t| t.get("cents"))
        .and_then(|c| c.as_f64())
        .unwrap_or(reading.cents as f64);
    Ok(json!({
        "ok": true,
        "detected": true,
        "sample_rate": sample_rate,
        "a4": a4,
        "tuning_mode": tuning_mode,
        "reading": {
            "freq_hz": reading.freq_hz,
            "midi": reading.midi,
            "note": note,
            "octave": octave,
            "note_label": format!("{note}{octave}"),
            "cents": reading.cents,
            "display_cents": display_cents,
            "in_tune": display_cents.abs() <= 5.0,
            "confidence": reading.confidence,
            "rms_db": reading.rms_db,
            "target": target,
        },
    }))
}

/// Comando validate_asset: kind "ir" ou "amp", name o nome
/// do arquivo e data_hex o conteúdo em hex, com teto de
/// 4 MiB conferido antes de decodificar. Estrutura inválida
/// é erro ok false; válido volta metadados e avisos, sem
/// afirmar aceitação pelo pedal.
/// Conteúdo de arquivo em hex com teto de 4 MiB conferido
/// antes de decodificar.
fn data_hex_arg(v: &Value) -> Result<Vec<u8>, String> {
    let data_hex = v
        .get("data_hex")
        .and_then(|d| d.as_str())
        .ok_or("faltou data_hex, o conteúdo do arquivo em hex")?;
    let hex_chars = data_hex
        .bytes()
        .filter(|b| !b.is_ascii_whitespace())
        .count();
    if hex_chars > assets::MAX_ASSET_BYTES * 2 {
        return Err(format!(
            "arquivo passa do teto de 4 MiB: {} bytes em hex",
            hex_chars / 2
        ));
    }
    from_hex(data_hex)
}

fn validate_asset_command(v: &Value) -> Result<Value, String> {
    let kind = v
        .get("kind")
        .and_then(|k| k.as_str())
        .ok_or("faltou kind, ir ou amp")?;
    let name = v
        .get("name")
        .and_then(|n| n.as_str())
        .ok_or("faltou name, o nome do arquivo")?;
    let data = data_hex_arg(v)?;
    let asset = assets::validate_asset(kind, name, &data)?;
    Ok(json!({"ok": true, "valid": true, "asset": asset}))
}

/// Comando build_ir_cab_buffer: name e data_hex do WAV de
/// IR, level opcional de 0 a 100 com padrão 50. Devolve o
/// buffer CAB de 4096 bytes em hex, com samples, truncated
/// e sourceRate da fonte.
fn build_ir_cab_buffer_command(v: &Value) -> Result<Value, String> {
    let name = v
        .get("name")
        .and_then(|n| n.as_str())
        .ok_or("faltou name, o nome do arquivo")?;
    let level = match v.get("level") {
        None | Some(Value::Null) => assets::CAB_DEFAULT_LEVEL,
        Some(value) => value
            .as_u64()
            .filter(|level| *level <= 100)
            .ok_or("level precisa ser inteiro de 0 a 100")? as u8,
    };
    let data = data_hex_arg(v)?;
    let cab = assets::build_ir_cab_buffer(name, &data, level)?;
    Ok(json!({
        "ok": true,
        "buffer_hex": to_hex(&cab.buffer),
        "buffer_bytes": cab.buffer.len(),
        "samples": cab.samples,
        "truncated": cab.truncated,
        "sourceRate": cab.source_rate,
        "source_rate": cab.source_rate,
        "target_rate": assets::CAB_TARGET_SAMPLE_RATE,
        "source_frames": cab.source_frames,
        "source_channels": cab.source_channels,
        "level": cab.level,
        "warnings": serde_json::to_value(&cab.warnings).map_err(|e| e.to_string())?,
    }))
}

/// Escrita no espaço de modelos, tipo 5, mesmo enquadramento
/// das escritas de preset: tipo, endereço, comprimento de 3
/// bytes e dados, com a mesma soma de conferência. Só os
/// endereços fechados do envio de IR entram aqui.
fn frame_write_model(addr: u32, data: &[u8]) -> Vec<u8> {
    let mut body = Vec::with_capacity(8 + data.len());
    body.push(5);
    body.extend_from_slice(&addr.to_le_bytes());
    body.extend_from_slice(&(data.len() as u32).to_le_bytes()[..3]);
    body.extend_from_slice(data);
    frame(CMD_WRITE, &body)
}

/// Quadros do envio de IR a um slot de cab, na sequência da
/// fonte aberta mefcs-mcp, firmware 098 por USB, com o mesmo
/// quadro Bluetooth provado no firmware 96 e o envio que o
/// app original fazia neste pedal: buffer CAB de 4096 bytes
/// em 0x2000 do espaço 5, em blocos de 1015 bytes com ACK de
/// cada bloco, carregar na cadeia ao vivo em 0xA0000000 com
/// 02 e guardar no slot em 0xF0000100 mais slot menos um,
/// com 00. Slot de 1 a 8, nível de 0 a 100. Nenhum outro
/// endereço de modelo é montado aqui: amp fica fora até a
/// prova do mapa AM2 ou AM3 do firmware 96.
fn ir_upload_frames(
    name: &str,
    data: &[u8],
    slot: u32,
    level: u8,
) -> Result<(Vec<Vec<u8>>, assets::IrCabBuffer), String> {
    if !(1..=8).contains(&slot) {
        return Err(format!("slot de cab fora de 1 a 8: {slot}"));
    }
    let cab = assets::build_ir_cab_buffer(name, data, level)?;
    let mut frames = Vec::new();
    let mut offset = 0usize;
    while offset < cab.buffer.len() {
        let end = (offset + 1015).min(cab.buffer.len());
        frames.push(frame_write_model(
            0x2000 + offset as u32,
            &cab.buffer[offset..end],
        ));
        offset = end;
    }
    frames.push(frame_write_model(0xA000_0000, &[2]));
    frames.push(frame_write_model(0xF000_0100 + (slot - 1), &[0]));
    Ok((frames, cab))
}

/// Comando ir_upload_frames: name, data_hex, slot de 1 a 8 e
/// level opcional. Devolve os quadros em hex na ordem do
/// envio, com samples e truncated do buffer CAB.
fn ir_upload_frames_command(v: &Value) -> Result<Value, String> {
    let name = v
        .get("name")
        .and_then(|n| n.as_str())
        .ok_or("faltou name, o nome do arquivo")?;
    let slot = v
        .get("slot")
        .and_then(|s| s.as_u64())
        .filter(|slot| (1..=8).contains(slot))
        .ok_or("slot precisa ser inteiro de 1 a 8")? as u32;
    let level = match v.get("level") {
        None | Some(Value::Null) => assets::CAB_DEFAULT_LEVEL,
        Some(value) => value
            .as_u64()
            .filter(|level| *level <= 100)
            .ok_or("level precisa ser inteiro de 0 a 100")? as u8,
    };
    let data = data_hex_arg(v)?;
    let (frames, cab) = ir_upload_frames(name, &data, slot, level)?;
    Ok(json!({
        "ok": true,
        "frames_hex": frames.iter().map(|f| to_hex(f)).collect::<Vec<_>>(),
        "slot": slot,
        "level": level,
        "samples": cab.samples,
        "truncated": cab.truncated,
        "source_rate": cab.source_rate,
        "warnings": serde_json::to_value(&cab.warnings).map_err(|e| e.to_string())?,
    }))
}

/// Fronteira com o Kotlin: comando JSON entra, resposta JSON sai.
pub fn command(input: &str) -> String {
    let result: Result<Value, String> = (|| {
        let v: Value = serde_json::from_str(input).map_err(|e| e.to_string())?;
        let cmd = v.get("cmd").and_then(|c| c.as_str()).unwrap_or("");
        match cmd {
            "version" => Ok(json!({"ok": true, "version": env!("CARGO_PKG_VERSION")})),
            "demo_preset" => Ok(json!({"ok": true, "preset": preset_json(&Preset::demo())})),
            "decode_preset" => {
                let p = Preset::from_bytes(&bytes_arg(&v, "bytes")?)?;
                Ok(json!({"ok": true, "preset": preset_json(&p)}))
            }
            "export_json" => {
                let nome = v.get("nome").and_then(|n| n.as_str()).unwrap_or("Preset");
                let p = Preset::from_bytes(&bytes_arg(&v, "bytes")?)?;
                Ok(json!({"ok": true, "text": export_json(nome, &p)?}))
            }
            "import_json" => {
                let text = v
                    .get("text")
                    .and_then(|t| t.as_str())
                    .ok_or("faltou o texto do arquivo")?;
                let (nome, p) = import_json(text)?;
                Ok(json!({"ok": true, "nome": nome, "preset": preset_json(&p)}))
            }
            "frame_query" => Ok(json!({"ok": true, "hex": to_hex(&frame_query())})),
            "frame_read" => {
                let tipo = v.get("tipo").and_then(|t| t.as_u64()).unwrap_or(4) as u8;
                let addr = v.get("addr").and_then(|a| a.as_u64()).unwrap_or(0) as u32;
                let len = v.get("len").and_then(|l| l.as_u64()).unwrap_or(0) as u32;
                Ok(json!({"ok": true, "hex": to_hex(&frame_read(tipo, addr, len)?)}))
            }
            "frame_write_knob" => {
                let bytes = bytes_arg(&v, "bytes")?;
                Ok(json!({"ok": true, "hex": to_hex(&frame_write_knob_block(&bytes)?)}))
            }
            "frame_write_switch" => {
                let index = v.get("index").and_then(|i| i.as_u64()).unwrap_or(99) as u32;
                let on = v.get("on").and_then(|o| o.as_bool()).unwrap_or(false);
                Ok(json!({"ok": true, "hex": to_hex(&frame_write_switch(index, on)?)}))
            }
            "frame_write_led" => {
                let bytes = bytes_arg(&v, "bytes")?;
                Ok(json!({"ok": true, "hex": to_hex(&frame_write_led(&bytes)?)}))
            }
            "frame_write_slot" => {
                let slot = v.get("slot").and_then(|s| s.as_u64()).unwrap_or(99) as u32;
                let bytes = bytes_arg(&v, "bytes")?;
                Ok(json!({"ok": true, "hex": to_hex(&frame_write_stored_slot(slot, &bytes)?)}))
            }
            "frame_write_bypass" => {
                let slot = v.get("slot").and_then(|s| s.as_u64()).unwrap_or(99) as u32;
                Ok(json!({"ok": true, "hex": to_hex(&frame_write_bypass(slot)?)}))
            }
            "frame_write_loopback" => {
                let on = v.get("on").and_then(|o| o.as_bool()).unwrap_or(false);
                Ok(json!({"ok": true, "hex": to_hex(&frame_write_loopback(on))}))
            }
            "validate_tkg" => {
                let p = import_tkg(&bytes_arg(&v, "hex")?)?;
                Ok(json!({"ok": true, "preset": preset_json(&p)}))
            }
            "frame_write_commit" => Ok(json!({"ok": true, "hex": to_hex(&frame_write_commit())})),
            "frame_write_select" => {
                let slot = v.get("slot").and_then(|s| s.as_u64()).unwrap_or(99) as u32;
                Ok(json!({"ok": true, "hex": to_hex(&frame_write_select(slot)?)}))
            }
            "check_ack" => {
                check_write_ack(&bytes_arg(&v, "hex")?)?;
                Ok(json!({"ok": true}))
            }
            "parse_reply" => {
                let r = parse_frame(&bytes_arg(&v, "hex")?)?;
                Ok(json!({
                    "ok": true, "cmd": r.cmd, "body_hex": to_hex(&r.body),
                    "body": r.body,
                }))
            }
            "assemble_bank" => {
                let header = bytes_arg(&v, "header_hex")?;
                let arr = v
                    .get("presets_hex")
                    .and_then(|x| x.as_array())
                    .ok_or("faltou presets_hex")?;
                let mut pieces = Vec::with_capacity(arr.len());
                for item in arr {
                    pieces.push(from_hex(item.as_str().ok_or("preset em hex inválido")?)?);
                }
                let image = assemble_bank(&header, &pieces)?;
                let presets = decode_bank(&image)?;
                let list: Vec<Value> = presets.iter().map(preset_json).collect();
                Ok(json!({"ok": true, "bank_hex": to_hex(&image), "presets": list}))
            }
            "decode_bank" => {
                let presets = decode_bank(&bytes_arg(&v, "hex")?)?;
                let list: Vec<Value> = presets.iter().map(preset_json).collect();
                Ok(json!({"ok": true, "presets": list}))
            }
            "tuner_detect" => tuner_detect_command(&v),
            "validate_asset" => validate_asset_command(&v),
            "build_ir_cab_buffer" => build_ir_cab_buffer_command(&v),
            "ir_upload_frames" => ir_upload_frames_command(&v),
            _ => Err(format!("comando desconhecido: {cmd}")),
        }
    })();
    match result {
        Ok(v) => v.to_string(),
        Err(e) => json!({"ok": false, "error": e}).to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn quadro_de_consulta_bate_com_a_fonte() {
        assert_eq!(to_hex(&frame_query()), "005911000000ff");
    }

    #[test]
    fn quadro_de_leitura_do_preset_atual_bate_com_a_fonte() {
        // Exemplo trabalhado da documentação aberta do openvave.
        let f = frame_read(4, 0x1000_0000, 21).unwrap();
        assert_eq!(to_hex(&f), "0059230800000400000010150000d6");
    }

    #[test]
    fn leitura_fora_da_lista_e_recusada() {
        assert!(frame_read(4, 0xF000_0000, 0).is_err());
        assert!(frame_read(4, 0xE000_0000, 1).is_err());
        assert!(frame_read(4, 0x1000_0000, 22).is_err());
        assert!(frame_read(6, 0, 4096).is_err());
    }

    #[test]
    fn resposta_com_soma_errada_e_recusada() {
        let mut f = frame_query();
        let last = f.len() - 1;
        f[last] ^= 0xFF;
        assert!(parse_frame(&f).is_err());
    }

    #[test]
    fn remontagem_junta_notificacoes() {
        // Resposta sintética de leitura do preset atual, partida
        // em duas notificações.
        let data: Vec<u8> = (0..21u8).collect();
        let mut body = vec![4u8];
        body.extend_from_slice(&0x1000_0000u32.to_le_bytes());
        body.extend_from_slice(&21u32.to_le_bytes()[..3]);
        body.extend_from_slice(&data);
        let wire = frame(CMD_READ, &body);
        let mut r = Reassembler::new();
        assert!(r.feed(&wire[..10]).unwrap().is_empty());
        let out = r.feed(&wire[10..]).unwrap();
        assert_eq!(out.len(), 1);
        assert_eq!(out[0].cmd, CMD_READ);
        assert_eq!(&out[0].body[8..], &data[..]);
    }

    #[test]
    fn preset_demo_valida_e_volta_igual() {
        let p = Preset::demo();
        assert_eq!(Preset::from_bytes(&p.to_bytes()).unwrap(), p);
    }

    #[test]
    fn preset_fora_da_faixa_e_recusado() {
        let mut b = Preset::demo().to_bytes();
        b[5] = 9;
        assert!(Preset::from_bytes(&b).is_err());
        let mut b = Preset::demo().to_bytes();
        b[6] = 200;
        assert!(Preset::from_bytes(&b).is_err());
    }

    #[test]
    fn banco_de_36_presets_decodifica() {
        let mut img = vec![0xA5, 0x5A];
        for _ in 0..36 {
            img.extend_from_slice(&Preset::demo().to_bytes());
        }
        assert_eq!(decode_bank(&img).unwrap().len(), 36);
        img[0] = 0;
        assert!(decode_bank(&img).is_err());
    }

    #[test]
    fn quadros_da_leitura_em_pedacos_batem_com_a_fonte() {
        // Cabeçalho, primeiro e último preset guardado e imagem
        // inteira: mesmos endereços e tamanhos do backup aberto.
        assert_eq!(
            to_hex(&frame_read(4, 0, 2).unwrap()),
            "0059230800000400000000020000f9"
        );
        assert_eq!(
            to_hex(&frame_read(4, 2, 21).unwrap()),
            "0059230800000402000000150000e4"
        );
        assert_eq!(
            to_hex(&frame_read(4, 2 + 21 * 35, 21).unwrap()),
            "00592308000004e102000015000003"
        );
        // Pedido da imagem inteira citado na fonte aberta.
        assert_eq!(
            to_hex(&frame_read(4, 0, 758).unwrap()),
            "0059230800000400000000f6020003"
        );
    }

    #[test]
    fn remontagem_em_pedacos_iguala_a_imagem() {
        let pieces: Vec<Vec<u8>> = (0..36)
            .map(|_| Preset::demo().to_bytes().to_vec())
            .collect();
        let image = assemble_bank(&[0xA5, 0x5A], &pieces).unwrap();
        assert_eq!(image.len(), BANK_LEN);
        assert_eq!(decode_bank(&image).unwrap().len(), 36);
        assert!(assemble_bank(&[0, 0], &pieces).is_err());
        assert!(assemble_bank(&[0xA5, 0x5A], &pieces[..35]).is_err());
    }

    #[test]
    fn remontagem_da_resposta_grande_em_notificacoes() {
        // Resposta de 773 bytes da imagem, partida como no pedal
        // real da fonte (182 bytes) e no MTU mínimo (20 bytes).
        let mut body = vec![4u8];
        body.extend_from_slice(&0u32.to_le_bytes());
        body.extend_from_slice(&758u32.to_le_bytes()[..3]);
        body.extend_from_slice(&vec![0xA5u8; 758]);
        let wire = frame(CMD_READ, &body);
        assert_eq!(wire.len(), 773);
        for chunk in [182usize, 20] {
            let mut r = Reassembler::new();
            let mut out = Vec::new();
            for piece in wire.chunks(chunk) {
                out.extend(r.feed(piece).unwrap());
            }
            assert_eq!(out.len(), 1);
            assert_eq!(out[0].body.len(), 766);
        }
    }

    #[test]
    fn exportar_e_importar_preset_local() {
        let p = Preset::demo();
        let text = export_json("Limpo de demonstração", &p).unwrap();
        let (nome, back) = import_json(&text).unwrap();
        assert_eq!(nome, "Limpo de demonstração");
        assert_eq!(back, p);
        assert!(import_json("{}").is_err());
    }

    #[test]
    fn rotulos_de_zona() {
        assert_eq!(typed_label("mod_fx", 0), "chorus 1");
        assert_eq!(typed_label("reverb_decay", 43), "room (zona morta)");
        assert_eq!(typed_label("delay_mix", 127), "dual 40");
    }

    #[test]
    fn quadros_de_escrita_batem_com_a_fonte() {
        // Preset da captura de firmware 96 da fonte aberta, com o
        // ganho em 90 como na sessão de gravar dela.
        let preset: [u8; 21] = [
            0x01, 0x00, 0x00, 0x01, 0x0f, 0x04, 0x5a, 0x3c, 0x46, 0x32, 0x32, 0x00, 0x00, 0x00,
            0x00, 0x05, 0x04, 0x07, 0x43, 0x16, 0x43,
        ];
        // Bloco de botões: exemplo trabalhado da fonte aberta.
        assert_eq!(
            to_hex(&frame_write_knob_block(&preset).unwrap()),
            "00592216000004040000100e00000f045a3c4632320000000005040776"
        );
        // Slot guardado 1C, índice 2, endereço 2 mais 21 vezes 2.
        assert_eq!(
            to_hex(&frame_write_stored_slot(2, &preset).unwrap()),
            "0059221d0000042c000000150000010000010f045a3c46323200000000050407431643b9"
        );
        // Chave do amp desligando, um byte em 0x10000000.
        assert_eq!(
            to_hex(&frame_write_switch(0, false).unwrap()),
            "005922090000040000001001000000ea"
        );
        // Seleção do preset 1C e commit: quadros citados na fonte.
        assert_eq!(
            to_hex(&frame_write_select(2).unwrap()),
            "00592209000004020000e00100000117"
        );
        assert_eq!(
            to_hex(&frame_write_commit()),
            "00592208000004000000f00000000b"
        );
    }

    #[test]
    fn escrita_fora_da_lista_e_recusada() {
        let preset = Preset::demo().to_bytes();
        assert!(frame_write_stored_slot(36, &preset).is_err());
        assert!(frame_write_select(36).is_err());
        assert!(frame_write_switch(4, true).is_err());
        let mut bad = preset;
        bad[6] = 200;
        assert!(frame_write_stored_slot(0, &bad).is_err());
        assert!(frame_write_knob_block(&bad).is_err());
        assert!(frame_write_stored_slot(0, &preset[..20]).is_err());
    }

    #[test]
    fn ack_de_escrita_precisa_ser_exato() {
        assert!(check_write_ack(&WRITE_ACK).is_ok());
        assert!(check_write_ack(&[0x00, 0x59, 0x00, 0x01, 0x00, 0x00, 0x01, 0xFE]).is_err());
        assert!(check_write_ack(&[]).is_err());
        let out = command(r#"{"cmd":"check_ack","hex":"00590001000000ff"}"#);
        assert!(out.contains("\"ok\":true"), "{out}");
        let out = command(r#"{"cmd":"frame_write_select","slot":36}"#);
        assert!(out.contains("\"ok\":false"), "{out}");
    }

    #[test]
    fn quadros_de_bypass_e_loopback_batem_com_a_fonte() {
        // Bypass do preset 1B, índice 1, trecho citado na fonte.
        assert_eq!(
            to_hex(&frame_write_bypass(1).unwrap()),
            "00592209000004010000e10100000117"
        );
        assert!(frame_write_bypass(36).is_err());
        // Loopback desligado e ligado, trechos citados na fonte.
        assert_eq!(
            to_hex(&frame_write_loopback(false)),
            "00592209000004000000d0010000002a"
        );
        assert_eq!(
            to_hex(&frame_write_loopback(true)),
            "00592209000004000000d00100000129"
        );
    }

    #[test]
    fn nomes_de_amp_e_cab_do_manual_fw96() {
        assert_eq!(amp_name(0), Some("UWE-Twins 335"));
        assert_eq!(amp_name(3), Some("Friedman 100"));
        assert_eq!(amp_name(8), Some("EVH 5150 III 100S EL34"));
        assert_eq!(amp_name(9), None);
        assert_eq!(cab_name(0), Some("desligado"));
        assert_eq!(cab_name(4), Some("Mesa Boogie 4x12"));
        assert_eq!(cab_name(8), Some("Diezel V30 4x12"));
        assert_eq!(cab_name(9), None);
    }

    #[test]
    fn arquivo_tkg_de_um_preset() {
        let p = Preset::demo();
        let bytes = export_tkg(&p);
        assert_eq!(bytes.len(), 21);
        assert_eq!(import_tkg(&bytes).unwrap(), p);
        assert!(import_tkg(&bytes[..20]).is_err());
        let mut bad = bytes.clone();
        bad[5] = 9;
        assert!(import_tkg(&bad).is_err());
    }

    #[test]
    fn comando_json_de_leitura() {
        let out = command(r#"{"cmd":"frame_read","tipo":4,"addr":268435456,"len":21}"#);
        assert!(out.contains("0059230800000400000010150000d6"), "{out}");
        let out = command(r#"{"cmd":"frame_read","tipo":4,"addr":4026531840,"len":0}"#);
        assert!(out.contains("\"ok\":false"), "{out}");
    }

    fn tone_samples(freq: f32) -> Vec<f32> {
        let sr = 44_100.0f32;
        (0..11_025)
            .map(|i| {
                let t = i as f32 / sr;
                0.3 * (-t * 2.0).exp()
                    * ((2.0 * std::f32::consts::PI * freq * t).sin()
                        + 0.6 * (2.0 * std::f32::consts::PI * freq * 2.0 * t).sin())
            })
            .collect()
    }

    fn run_json(input: Value) -> Value {
        serde_json::from_str(&command(&input.to_string())).expect("resposta JSON")
    }

    #[test]
    fn comando_tuner_detect_cromatico_e_por_corda() {
        let out = run_json(json!({
            "cmd": "tuner_detect",
            "samples": tone_samples(110.0),
            "sample_rate": 44_100,
            "a4": 440.0,
            "tuning_mode": "cromatico",
            "selected_string": null,
        }));
        assert_eq!(out["ok"], true, "{out}");
        assert_eq!(out["detected"], true);
        assert_eq!(out["reading"]["note_label"], "A2");
        assert_eq!(out["reading"]["target"], Value::Null);
        assert!(out["reading"]["cents"].as_f64().unwrap().abs() < 6.0);
        assert_eq!(out["reading"]["in_tune"], true);

        // Corda escolhida: cents é contra o alvo, com número
        // da corda do jeito que a pessoa conta, 6 a 1.
        let out = run_json(json!({
            "cmd": "tuner_detect",
            "samples": tone_samples(110.0),
            "sample_rate": 44_100,
            "a4": 440.0,
            "tuning_mode": "violao-padrao",
            "selected_string": 1,
        }));
        assert_eq!(out["reading"]["target"]["target_label"], "A2");
        assert_eq!(out["reading"]["target"]["string_index"], 1);
        assert_eq!(out["reading"]["target"]["string_number"], 5);
        assert_eq!(out["reading"]["target"]["selected"], true);
        assert!(out["reading"]["display_cents"].as_f64().unwrap().abs() < 6.0);

        // Automática em Drop D acha a sexta corda sozinha.
        let out = run_json(json!({
            "cmd": "tuner_detect",
            "samples": tone_samples(73.42),
            "tuning_mode": "drop-d",
            "selected_string": null,
        }));
        assert_eq!(out["reading"]["target"]["string_index"], 0);
        assert_eq!(out["reading"]["target"]["target_label"], "D2");
        assert_eq!(out["reading"]["target"]["selected"], false);
    }

    #[test]
    fn comando_tuner_detect_silencio_e_entrada_invalida() {
        let out = run_json(json!({
            "cmd": "tuner_detect",
            "samples": vec![0.0f32; 8_192],
            "sample_rate": 44_100,
        }));
        assert_eq!(out["ok"], true);
        assert_eq!(out["detected"], false);
        assert_eq!(out["reading"], Value::Null);
        assert_eq!(out["tuning_mode"], "cromatico");
        assert_eq!(out["a4"], 440.0);

        for input in [
            json!({"cmd": "tuner_detect", "samples": tone_samples(110.0),
                   "tuning_mode": "inexistente"}),
            json!({"cmd": "tuner_detect", "samples": tone_samples(110.0),
                   "tuning_mode": "cromatico", "selected_string": 1}),
            json!({"cmd": "tuner_detect", "samples": tone_samples(110.0),
                   "tuning_mode": "drop-d", "selected_string": 6}),
            json!({"cmd": "tuner_detect", "samples": ["alto"]}),
            json!({"cmd": "tuner_detect"}),
        ] {
            let out = run_json(input);
            assert_eq!(out["ok"], false, "{out}");
        }
    }

    fn wav_pcm16_mono(frames: usize) -> Vec<u8> {
        let mut fmt = Vec::new();
        fmt.extend_from_slice(&1u16.to_le_bytes());
        fmt.extend_from_slice(&1u16.to_le_bytes());
        fmt.extend_from_slice(&44_100u32.to_le_bytes());
        fmt.extend_from_slice(&88_200u32.to_le_bytes());
        fmt.extend_from_slice(&2u16.to_le_bytes());
        fmt.extend_from_slice(&16u16.to_le_bytes());
        let mut body = Vec::new();
        body.extend_from_slice(b"WAVE");
        body.extend_from_slice(b"fmt ");
        body.extend_from_slice(&(fmt.len() as u32).to_le_bytes());
        body.extend_from_slice(&fmt);
        body.extend_from_slice(b"data");
        body.extend_from_slice(&((frames * 2) as u32).to_le_bytes());
        for frame in 0..frames {
            let v: i16 = if frame % 2 == 0 { 16_384 } else { -16_384 };
            body.extend_from_slice(&v.to_le_bytes());
        }
        let mut out = Vec::new();
        out.extend_from_slice(b"RIFF");
        out.extend_from_slice(&(body.len() as u32).to_le_bytes());
        out.extend_from_slice(&body);
        out
    }

    #[test]
    fn comando_validate_asset_ir_amp_e_teto() {
        let out = run_json(json!({
            "cmd": "validate_asset",
            "kind": "ir",
            "name": "cab.wav",
            "data_hex": to_hex(&wav_pcm16_mono(1_024)),
        }));
        assert_eq!(out["ok"], true, "{out}");
        assert_eq!(out["valid"], true);
        assert_eq!(out["asset"]["frames"], 1_024);
        assert_eq!(out["asset"]["known_slot_compatible"], true);
        assert_eq!(out["asset"]["pedal_acceptance_confirmed"], false);

        let nam = format!(
            r#"{{"version":"0.5.2","metadata":{{"name":"Teste","notes":"{}"}},"architecture":"LSTM","config":{{}},"weights":[0.1]}}"#,
            "x".repeat(160)
        );
        let out = run_json(json!({
            "cmd": "validate_asset",
            "kind": "amp",
            "name": "modelo.nam",
            "data_hex": to_hex(nam.as_bytes()),
        }));
        assert_eq!(out["ok"], true, "{out}");
        assert_eq!(out["asset"]["format"], "nam_json");
        assert_eq!(out["asset"]["architecture"], "LSTM");
        assert_eq!(out["asset"]["model_format"], "nam");
        assert_eq!(out["asset"]["firmware96_compatible"], false);
        assert_eq!(out["asset"]["local_only"], true);

        // Estrutura inválida, tipo desconhecido e teto de
        // 4 MiB conferido no hex antes de decodificar.
        let broken = format!("{{\"architecture\":{}", " ".repeat(160));
        for input in [
            json!({"cmd": "validate_asset", "kind": "ir", "name": "cab.wav",
                   "data_hex": to_hex(b"nao e wav")}),
            json!({"cmd": "validate_asset", "kind": "amp", "name": "modelo.nam",
                   "data_hex": to_hex(broken.as_bytes())}),
            json!({"cmd": "validate_asset", "kind": "preset", "name": "x.bin",
                   "data_hex": to_hex(&[1u8; 256])}),
            json!({"cmd": "validate_asset", "kind": "amp", "name": "modelo.bin",
                   "data_hex": "00".repeat(assets::MAX_ASSET_BYTES + 1)}),
            json!({"cmd": "validate_asset", "kind": "amp", "name": "modelo.bin",
                   "data_hex": "zz"}),
        ] {
            let out = run_json(input);
            assert_eq!(out["ok"], false, "{out}");
        }
    }

    #[test]
    fn comando_build_ir_cab_buffer() {
        let out = run_json(json!({
            "cmd": "build_ir_cab_buffer",
            "name": "cab.wav",
            "data_hex": to_hex(&wav_pcm16_mono(2_000)),
        }));
        assert_eq!(out["ok"], true, "{out}");
        assert_eq!(out["buffer_bytes"], 4_096);
        assert_eq!(out["samples"], 1_358);
        assert_eq!(out["truncated"], true);
        assert_eq!(out["sourceRate"], 44_100);
        assert_eq!(out["level"], 50);
        let hex = out["buffer_hex"].as_str().expect("buffer em hex");
        assert_eq!(hex.len(), 8_192);
        // CAB\0, 14 zeros, 0x01, nível 50 e a primeira
        // amostra 0,5 em int24 little-endian.
        assert!(hex.starts_with("43414200"), "{}", &hex[..64]);
        assert_eq!(&hex[36..40], "0132");
        assert_eq!(&hex[40..46], "000040");
        assert!(hex.ends_with("0000000000"));

        let out = run_json(json!({
            "cmd": "build_ir_cab_buffer",
            "name": "cab.wav",
            "data_hex": to_hex(&wav_pcm16_mono(16)),
            "level": 101,
        }));
        assert_eq!(out["ok"], false, "{out}");
    }

    #[test]
    fn comando_ir_upload_frames() {
        // 4096 bytes em blocos de 1015: quatro blocos cheios,
        // um de 36, carregar na cadeia e guardar no slot.
        let out = run_json(json!({
            "cmd": "ir_upload_frames",
            "name": "cab.wav",
            "data_hex": to_hex(&wav_pcm16_mono(1_024)),
            "slot": 3,
            "level": 50,
        }));
        assert_eq!(out["ok"], true, "{out}");
        assert_eq!(out["samples"], 1_024);
        assert_eq!(out["truncated"], false);
        let frames = out["frames_hex"].as_array().expect("quadros");
        assert_eq!(frames.len(), 7);
        let first = frames[0].as_str().expect("primeiro quadro");
        // Quadro de escrita: 00 59 22, comprimento do corpo,
        // tipo 5, endereço 0x2000 e 1015 bytes de dados.
        assert!(first.starts_with("005922"), "{first}");
        assert!(first.contains("0500200000f70300"), "{first}");
        let load = frames[5].as_str().expect("carregar na cadeia");
        assert!(load.contains("05000000a001000002"), "{load}");
        let store = frames[6].as_str().expect("guardar no slot");
        // Slot 3 guarda em 0xF0000102 com um byte 00.
        assert!(store.contains("05020100f001000000"), "{store}");
        // Cada quadro passa na conferência de soma do núcleo.
        for frame in frames {
            let bytes = from_hex(frame.as_str().expect("hex")).expect("bytes");
            parse_frame(&bytes).expect("soma do quadro");
        }
        // Slot fora de 1 a 8 e nível fora de 0 a 100 recusam.
        for input in [
            json!({"cmd": "ir_upload_frames", "name": "cab.wav",
                   "data_hex": to_hex(&wav_pcm16_mono(16)), "slot": 0}),
            json!({"cmd": "ir_upload_frames", "name": "cab.wav",
                   "data_hex": to_hex(&wav_pcm16_mono(16)), "slot": 9}),
            json!({"cmd": "ir_upload_frames", "name": "cab.wav",
                   "data_hex": to_hex(&wav_pcm16_mono(16)),
                   "slot": 1, "level": 101}),
        ] {
            let out = run_json(input);
            assert_eq!(out["ok"], false, "{out}");
        }
    }
}
