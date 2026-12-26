//! Validação local de arquivos de IR e de amp, antes de
//! qualquer envio ao pedal.
//!
//! Isto confere estrutura e devolve metadados e avisos de
//! compatibilidade conhecida. Não prova aceitação pelo
//! Tank-G: nenhum caminho aqui afirma que o firmware 96 vai
//! aceitar o arquivo, e todo relatório carrega
//! `pedal_acceptance_confirmed: false`. Estrutura quebrada é
//! erro; arquivo estruturalmente válido fora dos critérios
//! conhecidos volta válido com avisos, para a pessoa decidir.

use serde::Serialize;
use serde_json::Value;

/// Teto de tamanho de um arquivo de IR ou amp, 4 MiB.
pub const MAX_ASSET_BYTES: usize = 4 * 1024 * 1024;
/// Menor amp aceito: abaixo disto não há modelo plausível.
pub const MIN_AMP_BYTES: usize = 128;
/// Taxa mínima e máxima de um WAV de IR estruturalmente válido.
pub const IR_MIN_SAMPLE_RATE: u32 = 8_000;
pub const IR_MAX_SAMPLE_RATE: u32 = 96_000;
/// Critério de slot conhecido pela prévia: 44,1 kHz e no
/// máximo 2048 amostras por canal, com exemplo de 1024.
/// É critério conhecido, não prova de aceitação no pedal.
pub const IR_KNOWN_SLOT_SAMPLE_RATE: u32 = 44_100;
pub const IR_KNOWN_SLOT_MAX_FRAMES: usize = 2_048;
pub const IR_PREVIEW_EXAMPLE_FRAMES: usize = 1_024;

const MAX_NAME_CHARS: usize = 255;

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct AssetWarning {
    pub code: &'static str,
    pub message: &'static str,
}

fn warning(code: &'static str, message: &'static str) -> AssetWarning {
    AssetWarning { code, message }
}

#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct SlotCriteria {
    pub sample_rate: u32,
    pub max_frames: usize,
    pub preview_example_frames: usize,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct IrAsset {
    pub kind: &'static str,
    pub name: String,
    pub extension: Option<String>,
    pub size_bytes: usize,
    pub format: &'static str,
    /// "pcm16", "pcm24" ou "float32".
    pub audio_format: &'static str,
    pub channels: u16,
    pub sample_rate: u32,
    pub bits_per_sample: u16,
    pub container_bits_per_sample: u16,
    pub block_align: u16,
    pub byte_rate: u32,
    pub data_bytes: usize,
    /// Amostras por canal.
    pub frames: usize,
    pub total_samples: usize,
    pub duration_seconds: f64,
    pub duration_ms: f64,
    pub peak_amplitude: f32,
    /// None quando o IR é silêncio puro.
    pub rms_db: Option<f32>,
    pub silent: bool,
    /// Bate o critério conhecido de slot, 44,1 kHz e até
    /// 2048 amostras por canal. Não é prova do pedal.
    pub known_slot_compatible: bool,
    pub known_slot_criteria: SlotCriteria,
    pub pedal_acceptance_confirmed: bool,
    pub firmware_confirmation: &'static str,
    pub warnings: Vec<AssetWarning>,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct AmpAsset {
    pub kind: &'static str,
    pub name: String,
    pub extension: String,
    pub size_bytes: usize,
    /// "nam_json" ou "opaque_binary".
    pub format: &'static str,
    /// Formato do modelo: "am2", "am3", "am4", "nam" ou
    /// "unknown", por cabeçalho quando há e senão extensão.
    pub model_format: &'static str,
    pub header_format: Option<&'static str>,
    /// AM2 e AM3 são o caminho do firmware 96, AM4 exige o
    /// 97 e NAM é caminho do firmware 098. None é formato
    /// desconhecido, compatibilidade a confirmar.
    pub firmware96_compatible: Option<bool>,
    pub minimum_firmware: Option<&'static str>,
    /// "compatible_firmware_96", "requires_firmware_97",
    /// "firmware_098_path" ou "unknown_to_confirm".
    pub compatibility: &'static str,
    /// True quando o arquivo fica só neste aparelho, sem
    /// caminho de envio ao pedal no firmware atual.
    pub local_only: bool,
    pub recognized_fields: Vec<&'static str>,
    pub architecture: Option<String>,
    pub version: Option<String>,
    pub sample_rate: Option<f64>,
    pub model_name: Option<String>,
    pub gear_type: Option<String>,
    pub pedal_acceptance_confirmed: bool,
    pub firmware_confirmation: &'static str,
    pub warnings: Vec<AssetWarning>,
}

fn check_name(name: &str) -> Result<String, String> {
    let name = name.trim();
    if name.is_empty() {
        return Err("faltou o nome do arquivo".into());
    }
    if name.chars().count() > MAX_NAME_CHARS {
        return Err(format!(
            "nome do arquivo passa de {MAX_NAME_CHARS} caracteres"
        ));
    }
    Ok(name.to_string())
}

fn check_size(data: &[u8]) -> Result<(), String> {
    if data.len() > MAX_ASSET_BYTES {
        return Err(format!(
            "arquivo passa do teto de 4 MiB: {} bytes",
            data.len()
        ));
    }
    Ok(())
}

/// Extensão em minúsculas do último componente do nome, sem
/// o ponto. Nome só com extensão, como ".nam", não conta.
fn extension_of(name: &str) -> Option<String> {
    let base = name.rsplit(['/', '\\']).next().unwrap_or(name);
    let (stem, ext) = base.rsplit_once('.')?;
    if stem.is_empty() || ext.is_empty() {
        return None;
    }
    Some(ext.to_ascii_lowercase())
}

fn u16_le(data: &[u8], at: usize) -> u16 {
    u16::from_le_bytes([data[at], data[at + 1]])
}

fn u32_le(data: &[u8], at: usize) -> u32 {
    u32::from_le_bytes([data[at], data[at + 1], data[at + 2], data[at + 3]])
}

struct WavFmt {
    /// 1 é PCM inteiro, 3 é float IEEE, já resolvido o
    /// WAVE_FORMAT_EXTENSIBLE pelo GUID do subformato.
    format_code: u16,
    channels: u16,
    sample_rate: u32,
    byte_rate: u32,
    block_align: u16,
    container_bits: u16,
    valid_bits: u16,
}

/// Cauda do GUID KSDATAFORMAT_SUBTYPE_* depois do código de
/// formato de 4 bytes: {xxxxxxxx-0000-0010-8000-00aa00389b71}.
const SUBTYPE_GUID_TAIL: [u8; 12] = [
    0x00, 0x00, 0x10, 0x00, 0x80, 0x00, 0x00, 0xaa, 0x00, 0x38, 0x9b, 0x71,
];

fn parse_fmt(payload: &[u8]) -> Result<WavFmt, String> {
    if payload.len() < 16 {
        return Err(format!(
            "bloco fmt do WAV curto demais: {} bytes",
            payload.len()
        ));
    }
    let raw_format = u16_le(payload, 0);
    let container_bits = u16_le(payload, 14);
    let (format_code, valid_bits) = if raw_format == 0xFFFE {
        // WAVE_FORMAT_EXTENSIBLE: bits válidos em 18, GUID do
        // subformato em 24. Sem isso não dá para saber se é
        // PCM ou float, e chutar não é validação.
        if payload.len() < 40 {
            return Err("bloco fmt extensível do WAV curto demais".into());
        }
        if payload[28..40] != SUBTYPE_GUID_TAIL {
            return Err("subformato extensível do WAV não reconhecido".into());
        }
        let code = u32_le(payload, 24);
        if code > u16::MAX as u32 {
            return Err("subformato extensível do WAV não reconhecido".into());
        }
        let valid = u16_le(payload, 18);
        (code as u16, if valid == 0 { container_bits } else { valid })
    } else {
        (raw_format, container_bits)
    };
    Ok(WavFmt {
        format_code,
        channels: u16_le(payload, 2),
        sample_rate: u32_le(payload, 4),
        byte_rate: u32_le(payload, 8),
        block_align: u16_le(payload, 12),
        container_bits,
        valid_bits,
    })
}

/// Amostra normalizada de um canal, para pico e RMS. Float
/// não finito é estrutura quebrada, não amostra.
fn sample_value(fmt: &WavFmt, bytes: &[u8]) -> Result<f32, String> {
    match (fmt.format_code, fmt.valid_bits, fmt.container_bits) {
        (1, 16, 16) => Ok(i16::from_le_bytes([bytes[0], bytes[1]]) as f32 / 32_768.0),
        (1, 24, 24) => {
            let raw = (bytes[0] as i32) | ((bytes[1] as i32) << 8) | ((bytes[2] as i32) << 16);
            let signed = (raw << 8) >> 8;
            Ok(signed as f32 / 8_388_608.0)
        }
        // 24 bits válidos em contêiner de 32, alinhado à
        // esquerda como manda o fmt extensível.
        (1, 24, 32) => Ok(
            i32::from_le_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]) as f32 / 2_147_483_648.0,
        ),
        (3, 32, 32) => {
            let value = f32::from_le_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]);
            if value.is_finite() {
                Ok(value)
            } else {
                Err("WAV float32 com amostra não finita".into())
            }
        }
        _ => Err("formato de amostra do WAV não suportado".into()),
    }
}

/// Estrutura RIFF do WAV: fmt, data e fim do RIFF, sem
/// ainda julgar formato, canais ou taxa.
fn parse_wav_chunks(data: &[u8]) -> Result<(WavFmt, &[u8], usize), String> {
    if data.len() < 44 {
        return Err(format!(
            "arquivo curto demais para um WAV: {} bytes",
            data.len()
        ));
    }
    if &data[0..4] != b"RIFF" || &data[8..12] != b"WAVE" {
        return Err("arquivo não é um WAV RIFF".into());
    }
    let riff_size = u32_le(data, 4) as usize;
    if riff_size < 36 {
        return Err("cabeçalho RIFF do WAV curto demais".into());
    }
    let riff_end = 8usize
        .checked_add(riff_size)
        .ok_or("tamanho RIFF do WAV inválido")?;
    if riff_end > data.len() {
        return Err("WAV truncado: o RIFF promete mais bytes do que o arquivo tem".into());
    }

    let mut fmt: Option<WavFmt> = None;
    let mut audio: Option<&[u8]> = None;
    let mut offset = 12usize;
    while offset + 8 <= riff_end {
        let id = &data[offset..offset + 4];
        let size = u32_le(data, offset + 4) as usize;
        let start = offset + 8;
        let end = start
            .checked_add(size)
            .filter(|end| *end <= riff_end)
            .ok_or("WAV truncado: um bloco passa do fim do arquivo")?;
        match id {
            b"fmt " => {
                if fmt.is_some() {
                    return Err("WAV com dois blocos fmt".into());
                }
                fmt = Some(parse_fmt(&data[start..end])?);
            }
            b"data" => {
                if fmt.is_none() {
                    return Err("WAV com data antes do fmt".into());
                }
                if audio.is_some() {
                    return Err("WAV com dois blocos data".into());
                }
                audio = Some(&data[start..end]);
            }
            _ => {}
        }
        // Bloco ímpar tem um byte de enchimento; no último
        // bloco ele às vezes falta e isso não quebra o WAV.
        offset = if end == riff_end {
            end
        } else {
            end + (size % 2)
        };
    }
    if offset < riff_end && data[offset..riff_end].iter().any(|b| *b != 0) {
        return Err("WAV com resto incompleto depois do último bloco".into());
    }
    let fmt = fmt.ok_or("WAV sem bloco fmt")?;
    let audio = audio.ok_or("WAV sem bloco data")?;
    Ok((fmt, audio, riff_end))
}

/// Valida um IR em WAV: RIFF, fmt e data, PCM16, PCM24 ou
/// float32, mono ou estéreo, 8000 a 96000 Hz, até 4 MiB.
pub fn validate_ir(name: &str, data: &[u8]) -> Result<IrAsset, String> {
    let name = check_name(name)?;
    check_size(data)?;
    let (fmt, audio, riff_end) = parse_wav_chunks(data)?;

    let audio_format = match (fmt.format_code, fmt.valid_bits, fmt.container_bits) {
        (1, 16, 16) => "pcm16",
        (1, 24, 24) | (1, 24, 32) => "pcm24",
        (3, 32, 32) => "float32",
        (1, bits, _) => return Err(format!("WAV PCM de {bits} bits não suportado, só 16 ou 24")),
        (3, bits, _) => return Err(format!("WAV float de {bits} bits não suportado, só 32")),
        (code, _, _) => return Err(format!("formato de WAV não suportado: código {code}")),
    };
    if !(1..=2).contains(&fmt.channels) {
        return Err(format!(
            "WAV precisa ser mono ou estéreo, vieram {} canais",
            fmt.channels
        ));
    }
    if !(IR_MIN_SAMPLE_RATE..=IR_MAX_SAMPLE_RATE).contains(&fmt.sample_rate) {
        return Err(format!(
            "taxa do WAV fora de {IR_MIN_SAMPLE_RATE} a {IR_MAX_SAMPLE_RATE} Hz: {}",
            fmt.sample_rate
        ));
    }
    let expected_block = fmt.channels * (fmt.container_bits / 8);
    if fmt.block_align != expected_block {
        return Err(format!(
            "block_align do WAV não bate: {} em vez de {expected_block}",
            fmt.block_align
        ));
    }
    let expected_rate = fmt.sample_rate * expected_block as u32;
    if fmt.byte_rate != expected_rate {
        return Err(format!(
            "byte_rate do WAV não bate: {} em vez de {expected_rate}",
            fmt.byte_rate
        ));
    }
    if audio.is_empty() {
        return Err("WAV sem amostras no bloco data".into());
    }
    if audio.len() % fmt.block_align as usize != 0 {
        return Err("bloco data do WAV não fecha um quadro inteiro".into());
    }
    let frames = audio.len() / fmt.block_align as usize;
    let total_samples = frames * fmt.channels as usize;
    let bytes_per_sample = (fmt.container_bits / 8) as usize;

    let mut peak = 0.0f32;
    let mut squares = 0.0f64;
    for sample in audio.chunks_exact(bytes_per_sample) {
        let value = sample_value(&fmt, sample)?;
        peak = peak.max(value.abs());
        squares += (value as f64) * (value as f64);
    }
    let rms = (squares / total_samples as f64).sqrt();
    let silent = peak == 0.0;

    let extension = extension_of(&name);
    let mut warnings = Vec::new();
    if extension.as_deref() != Some("wav") {
        warnings.push(warning(
            "extension_not_wav",
            "O conteúdo é WAV, mas o nome não termina em .wav.",
        ));
    }
    if fmt.sample_rate != IR_KNOWN_SLOT_SAMPLE_RATE {
        warnings.push(warning(
            "sample_rate_not_44100",
            "A taxa não é 44,1 kHz, o critério conhecido de slot.",
        ));
    }
    if frames > IR_KNOWN_SLOT_MAX_FRAMES {
        warnings.push(warning(
            "frames_exceed_known_slot_max",
            "Passa de 2048 amostras por canal, o critério conhecido de slot.",
        ));
    } else if frames > IR_PREVIEW_EXAMPLE_FRAMES {
        warnings.push(warning(
            "frames_above_preview_example",
            "Mais longo que o exemplo de 1024 amostras da prévia.",
        ));
    }
    if fmt.channels == 2 {
        warnings.push(warning(
            "stereo_slot_unconfirmed",
            "Estéreo válido como WAV, sem confirmação de slot estéreo no pedal.",
        ));
    }
    if audio_format != "pcm16" {
        warnings.push(warning(
            "format_slot_unconfirmed",
            "Formato válido como WAV, sem confirmação deste formato no slot do pedal.",
        ));
    }
    if silent {
        warnings.push(warning(
            "silent_ir",
            "O IR é silêncio puro, todas as amostras são zero.",
        ));
    }
    if peak > 1.0 {
        warnings.push(warning(
            "peak_above_full_scale",
            "O pico passa de 1,0, acima da escala cheia.",
        ));
    }
    if riff_end < data.len() {
        warnings.push(warning(
            "trailing_bytes_after_riff",
            "Há bytes depois do fim do RIFF.",
        ));
    }
    warnings.push(warning(
        "pedal_acceptance_unconfirmed",
        "Aceitação pelo pedal ainda não confirmada no firmware 96.",
    ));

    Ok(IrAsset {
        kind: "ir",
        name,
        extension,
        size_bytes: data.len(),
        format: "wav",
        audio_format,
        channels: fmt.channels,
        sample_rate: fmt.sample_rate,
        bits_per_sample: fmt.valid_bits,
        container_bits_per_sample: fmt.container_bits,
        block_align: fmt.block_align,
        byte_rate: fmt.byte_rate,
        data_bytes: audio.len(),
        frames,
        total_samples,
        duration_seconds: frames as f64 / fmt.sample_rate as f64,
        duration_ms: frames as f64 * 1_000.0 / fmt.sample_rate as f64,
        peak_amplitude: peak,
        rms_db: if silent {
            None
        } else {
            Some((20.0 * rms.log10()) as f32)
        },
        silent,
        known_slot_compatible: fmt.sample_rate == IR_KNOWN_SLOT_SAMPLE_RATE
            && frames <= IR_KNOWN_SLOT_MAX_FRAMES,
        known_slot_criteria: SlotCriteria {
            sample_rate: IR_KNOWN_SLOT_SAMPLE_RATE,
            max_frames: IR_KNOWN_SLOT_MAX_FRAMES,
            preview_example_frames: IR_PREVIEW_EXAMPLE_FRAMES,
        },
        pedal_acceptance_confirmed: false,
        firmware_confirmation: "pending_firmware_96",
        warnings,
    })
}

/// Buffer CAB de IR provado na fonte aberta do firmware
/// 098: 4096 bytes, cabeçalho CAB\0 mais 14 zeros, byte 18
/// em 0x01, byte 19 com o nível de 0 a 100 e amostras mono
/// int24 little-endian a 44,1 kHz desde o offset 20, no
/// máximo 1358, resto completado com zeros.
pub const CAB_BUFFER_BYTES: usize = 4_096;
pub const CAB_MAX_SAMPLES: usize = 1_358;
pub const CAB_FADE_SAMPLES: usize = 64;
pub const CAB_TARGET_SAMPLE_RATE: u32 = 44_100;
pub const CAB_DEFAULT_LEVEL: u8 = 50;

#[derive(Debug, Clone, PartialEq)]
pub struct IrCabBuffer {
    pub buffer: Vec<u8>,
    /// Amostras mono escritas no buffer, até 1358.
    pub samples: usize,
    pub truncated: bool,
    pub source_rate: u32,
    pub source_frames: usize,
    pub source_channels: u16,
    pub level: u8,
    pub warnings: Vec<AssetWarning>,
}

/// Monta o buffer CAB a partir de um WAV de IR válido:
/// estéreo vira mono pela média dos canais, outra taxa é
/// reamostrada para 44,1 kHz por interpolação linear e o
/// que passar de 1358 amostras é truncado com fade de saída
/// nas últimas 64, avisado em warnings.
pub fn build_ir_cab_buffer(name: &str, data: &[u8], level: u8) -> Result<IrCabBuffer, String> {
    if level > 100 {
        return Err(format!("nível do CAB fora de 0 a 100: {level}"));
    }
    // A validação completa vem primeiro: WAV estruturalmente
    // inválido nunca vira buffer.
    let report = validate_ir(name, data)?;
    let (fmt, audio, _) = parse_wav_chunks(data)?;
    let bytes_per_sample = (fmt.container_bits / 8) as usize;
    let channels = fmt.channels as usize;

    let mut mono = Vec::with_capacity(report.frames);
    let mut clamped = false;
    for frame in audio.chunks_exact(fmt.block_align as usize) {
        let mut sum = 0.0f32;
        for channel in 0..channels {
            let start = channel * bytes_per_sample;
            sum += sample_value(&fmt, &frame[start..start + bytes_per_sample])?;
        }
        let value = sum / channels as f32;
        if value.abs() > 1.0 {
            clamped = true;
        }
        mono.push(value.clamp(-1.0, 1.0));
    }

    let mut warnings = Vec::new();
    if channels == 2 {
        warnings.push(warning(
            "stereo_downmixed_to_mono",
            "Estéreo misturado para mono pela média dos canais.",
        ));
    }
    let resampled: Vec<f32> = if fmt.sample_rate == CAB_TARGET_SAMPLE_RATE {
        mono
    } else {
        warnings.push(warning(
            "resampled_to_44100",
            "Reamostrado da taxa original para 44,1 kHz.",
        ));
        let out_len = ((mono.len() as f64 * CAB_TARGET_SAMPLE_RATE as f64 / fmt.sample_rate as f64)
            .round() as usize)
            .max(1);
        (0..out_len)
            .map(|i| {
                let pos = i as f64 * fmt.sample_rate as f64 / CAB_TARGET_SAMPLE_RATE as f64;
                let index = (pos.floor() as usize).min(mono.len() - 1);
                let frac = (pos - index as f64) as f32;
                let next = mono[(index + 1).min(mono.len() - 1)];
                mono[index] + (next - mono[index]) * frac
            })
            .collect()
    };

    let truncated = resampled.len() > CAB_MAX_SAMPLES;
    let samples = resampled.len().min(CAB_MAX_SAMPLES);
    let mut written: Vec<f32> = resampled[..samples].to_vec();
    if truncated {
        warnings.push(warning(
            "truncated_to_1358_samples",
            "IR truncado em 1358 amostras, com fade de saída nas últimas 64.",
        ));
        for j in 0..CAB_FADE_SAMPLES {
            let index = samples - CAB_FADE_SAMPLES + j;
            let factor = (CAB_FADE_SAMPLES - 1 - j) as f32 / (CAB_FADE_SAMPLES - 1) as f32;
            written[index] *= factor;
        }
    }
    if clamped {
        warnings.push(warning(
            "samples_clamped",
            "Amostras acima da escala cheia foram limitadas a 1,0.",
        ));
    }
    if report.silent {
        warnings.push(warning(
            "silent_ir",
            "O IR é silêncio puro, todas as amostras são zero.",
        ));
    }

    let mut buffer = vec![0u8; CAB_BUFFER_BYTES];
    buffer[0..3].copy_from_slice(b"CAB");
    // Byte 3 e os 14 seguintes já são zero.
    buffer[18] = 0x01;
    buffer[19] = level;
    for (i, value) in written.iter().enumerate() {
        let scaled = (value * 8_388_608.0)
            .round()
            .clamp(-8_388_608.0, 8_388_607.0) as i32;
        let offset = 20 + i * 3;
        buffer[offset..offset + 3].copy_from_slice(&scaled.to_le_bytes()[..3]);
    }

    Ok(IrCabBuffer {
        buffer,
        samples,
        truncated,
        source_rate: fmt.sample_rate,
        source_frames: report.frames,
        source_channels: fmt.channels,
        level,
        warnings,
    })
}

/// Campos de topo reconhecíveis num modelo de amp em JSON,
/// na linha do formato .nam conhecido.
const AMP_JSON_FIELDS: [&str; 9] = [
    "version",
    "metadata",
    "architecture",
    "config",
    "weights",
    "sample_rate",
    "input_level_dbu",
    "output_level_dbu",
    "loudness",
];

/// Compatibilidade honesta com o firmware 96 do pedal:
/// AM2 e AM3 entram, AM4 exige o 97 e NAM é caminho do
/// firmware 098, sem promessa de NAM no 96.
fn amp_compatibility(
    model_format: &str,
) -> (Option<bool>, Option<&'static str>, &'static str, bool) {
    match model_format {
        "am2" | "am3" => (Some(true), Some("96"), "compatible_firmware_96", false),
        "am4" => (Some(false), Some("97"), "requires_firmware_97", true),
        "nam" => (Some(false), Some("098"), "firmware_098_path", true),
        _ => (None, None, "unknown_to_confirm", true),
    }
}

fn amp_compatibility_warnings(model_format: &str) -> Vec<AssetWarning> {
    match model_format {
        "am2" | "am3" => vec![warning(
            "compatible_firmware_96",
            "Formato AM2/AM3 aceito pelo firmware 96; este arquivo ainda não foi testado no pedal.",
        )],
        "am4" => vec![
            warning(
                "am4_requires_firmware_97",
                "AM4 exige firmware 97, não entra no firmware 96 deste pedal.",
            ),
            warning(
                "stored_device_only",
                "Guardado só neste aparelho até o pedal ter firmware compatível.",
            ),
        ],
        "nam" => vec![
            warning(
                "nam_firmware_098_path",
                "NAM é caminho do firmware 098, sem promessa de funcionar no 96.",
            ),
            warning(
                "stored_device_only",
                "Guardado só neste aparelho até o pedal ter firmware compatível.",
            ),
        ],
        _ => vec![warning(
            "format_to_confirm_firmware_96",
            "Formato de amp a confirmar no firmware 96, aceitação não provada.",
        )],
    }
}

/// Formato declarado pela extensão, quando ela declara um.
fn extension_model_format(extension: &str) -> Option<&'static str> {
    match extension {
        "am2data" => Some("am2"),
        "am3data" => Some("am3"),
        "am4data" => Some("am4"),
        "nam" => Some("nam"),
        _ => None,
    }
}

/// Formato declarado no cabeçalho, quando o arquivo começa
/// com o token ASCII do formato. Sem token claro no início
/// devolve None e vale a extensão, sem chutar magic bytes.
fn header_model_format(data: &[u8]) -> Option<&'static str> {
    let mut rest = data;
    if rest.starts_with(&[0xEF, 0xBB, 0xBF]) {
        rest = &rest[3..];
    }
    while let Some((first, tail)) = rest.split_first() {
        if first.is_ascii_whitespace() {
            rest = tail;
        } else {
            break;
        }
    }
    for (token, format) in [
        ("AM2DATA", "am2"),
        ("AM3DATA", "am3"),
        ("AM4DATA", "am4"),
        ("AM2", "am2"),
        ("AM3", "am3"),
        ("AM4", "am4"),
        ("NAM", "nam"),
    ] {
        if let Some(after) = rest.strip_prefix(token.as_bytes()) {
            match after.first() {
                None => return Some(format),
                Some(byte) if !byte.is_ascii_alphanumeric() => return Some(format),
                _ => {}
            }
        }
    }
    None
}

fn amp_json_asset(
    name: String,
    extension: String,
    size_bytes: usize,
    data: &[u8],
) -> Result<AmpAsset, String> {
    let value: Value =
        serde_json::from_slice(data).map_err(|e| format!("JSON do amp quebrado: {e}"))?;
    let object = value
        .as_object()
        .ok_or("JSON do amp precisa ser um objeto com campos do modelo")?;
    let recognized: Vec<&'static str> = AMP_JSON_FIELDS
        .iter()
        .copied()
        .filter(|field| object.contains_key(*field))
        .collect();
    let structural = ["architecture", "config", "weights"]
        .iter()
        .any(|field| object.contains_key(*field));
    if recognized.len() < 2 || !structural {
        return Err(
            "JSON sem campos reconhecíveis de amp, como architecture, config ou weights".into(),
        );
    }

    let architecture = object
        .get("architecture")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string());
    let version = object.get("version").and_then(|v| match v {
        Value::String(s) => Some(s.clone()),
        Value::Number(n) => Some(n.to_string()),
        _ => None,
    });
    let sample_rate = object.get("sample_rate").and_then(|v| v.as_f64());
    let metadata = object.get("metadata").and_then(|v| v.as_object());
    let model_name = metadata
        .and_then(|m| m.get("name"))
        .and_then(|v| v.as_str())
        .map(|s| s.to_string());
    let gear_type = metadata
        .and_then(|m| m.get("gear_type"))
        .and_then(|v| v.as_str())
        .map(|s| s.to_string());

    let mut warnings = Vec::new();
    if !object.contains_key("weights") {
        warnings.push(warning(
            "missing_weights",
            "Sem o campo weights, pode não ser um modelo completo.",
        ));
    }
    if let Some(arch) = &architecture {
        if !arch.eq_ignore_ascii_case("WaveNet") && !arch.eq_ignore_ascii_case("LSTM") {
            warnings.push(warning(
                "unknown_architecture",
                "Arquitetura fora das conhecidas WaveNet e LSTM.",
            ));
        }
    }
    if let Some(rate) = sample_rate {
        if rate != IR_KNOWN_SLOT_SAMPLE_RATE as f64 {
            warnings.push(warning(
                "sample_rate_not_44100",
                "A taxa declarada do modelo não é 44,1 kHz.",
            ));
        }
    }
    // JSON com campos do modelo é NAM, salvo quando a
    // extensão declara um contêiner AM2, AM3 ou AM4.
    let header_format = header_model_format(data);
    let model_format = header_format
        .or_else(|| extension_model_format(&extension))
        .unwrap_or("nam");
    let (firmware96_compatible, minimum_firmware, compatibility, local_only) =
        amp_compatibility(model_format);
    warnings.extend(amp_compatibility_warnings(model_format));

    Ok(AmpAsset {
        kind: "amp",
        name,
        extension,
        size_bytes,
        format: "nam_json",
        model_format,
        header_format,
        firmware96_compatible,
        minimum_firmware,
        compatibility,
        local_only,
        recognized_fields: recognized,
        architecture,
        version,
        sample_rate,
        model_name,
        gear_type,
        pedal_acceptance_confirmed: false,
        firmware_confirmation: compatibility,
        warnings,
    })
}

/// Fecha o relatório de amp avisando quando o cabeçalho
/// declara um formato e a extensão declara outro. Vale o
/// cabeçalho, que é o conteúdo falando de si.
fn finish_amp(mut asset: AmpAsset) -> AmpAsset {
    if let (Some(header), Some(declared)) = (
        asset.header_format,
        extension_model_format(&asset.extension),
    ) {
        if header != declared {
            asset.warnings.push(warning(
                "header_extension_mismatch",
                "O cabeçalho declara outro formato que a extensão; vale o cabeçalho.",
            ));
        }
    }
    asset
}

/// Valida um amp entre 128 bytes e 4 MiB: .am2data, .am3data
/// e .am4data dos formatos AM, .nam em JSON com campos
/// reconhecíveis ou binário, e .amp, .bin ou .json genéricos.
/// Reconhece por cabeçalho quando há token no início e senão
/// pela extensão, com compatibilidade honesta com o
/// firmware 96. JSON quebrado ou sem campos do modelo é erro.
pub fn validate_amp(name: &str, data: &[u8]) -> Result<AmpAsset, String> {
    let name = check_name(name)?;
    check_size(data)?;
    if data.len() < MIN_AMP_BYTES {
        return Err(format!(
            "amp curto demais: {} bytes, o mínimo é {MIN_AMP_BYTES}",
            data.len()
        ));
    }
    let extension = extension_of(&name)
        .filter(|ext| {
            ["am2data", "am3data", "am4data", "nam", "amp", "bin", "json"].contains(&ext.as_str())
        })
        .ok_or("amp precisa terminar em .am2data, .am3data, .am4data, .nam, .amp, .bin ou .json")?;

    let trimmed: &[u8] = {
        let mut rest = data;
        if rest.starts_with(&[0xEF, 0xBB, 0xBF]) {
            rest = &rest[3..];
        }
        while let Some((first, tail)) = rest.split_first() {
            if first.is_ascii_whitespace() {
                rest = tail;
            } else {
                break;
            }
        }
        rest
    };
    let looks_json = matches!(trimmed.first(), Some(b'{') | Some(b'['));
    // .json sempre é JSON, e .nam começando com chave também:
    // quebrado aí é erro, não binário disfarçado. Em .amp e
    // .bin, chave inicial pode ser byte de binário opaco, só
    // vira JSON se analisar e tiver campos do modelo.
    if extension == "json" || (extension == "nam" && looks_json) {
        return amp_json_asset(name, extension, data.len(), data).map(finish_amp);
    }
    if looks_json {
        if let Ok(asset) = amp_json_asset(name.clone(), extension.clone(), data.len(), data) {
            return Ok(finish_amp(asset));
        }
    }
    if data.starts_with(b"RIFF") && data.get(8..12) == Some(b"WAVE".as_slice()) {
        return Err("arquivo parece um WAV, não um amp".into());
    }
    if data.iter().all(|b| *b == 0) {
        return Err("amp só com bytes zero, sem modelo dentro".into());
    }
    let header_format = header_model_format(data);
    let model_format = header_format
        .or_else(|| extension_model_format(&extension))
        .unwrap_or("unknown");
    let (firmware96_compatible, minimum_firmware, compatibility, local_only) =
        amp_compatibility(model_format);
    let mut warnings = vec![warning(
        "opaque_binary_unverified",
        "Binário opaco: tamanho, extensão e cabeçalho conferidos, conteúdo não verificado.",
    )];
    warnings.extend(amp_compatibility_warnings(model_format));
    Ok(finish_amp(AmpAsset {
        kind: "amp",
        name,
        extension,
        size_bytes: data.len(),
        format: "opaque_binary",
        model_format,
        header_format,
        firmware96_compatible,
        minimum_firmware,
        compatibility,
        local_only,
        recognized_fields: Vec::new(),
        architecture: None,
        version: None,
        sample_rate: None,
        model_name: None,
        gear_type: None,
        pedal_acceptance_confirmed: false,
        firmware_confirmation: compatibility,
        warnings,
    }))
}

/// Valida pelo tipo pedido, "ir" ou "amp", e devolve o
/// relatório como JSON pronto para a fronteira.
pub fn validate_asset(kind: &str, name: &str, data: &[u8]) -> Result<Value, String> {
    match kind {
        "ir" => serde_json::to_value(validate_ir(name, data)?).map_err(|e| e.to_string()),
        "amp" => serde_json::to_value(validate_amp(name, data)?).map_err(|e| e.to_string()),
        _ => Err(format!(
            "tipo de arquivo desconhecido: {kind}, use ir ou amp"
        )),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn chunk(id: &[u8; 4], payload: &[u8]) -> Vec<u8> {
        let mut out = Vec::new();
        out.extend_from_slice(id);
        out.extend_from_slice(&(payload.len() as u32).to_le_bytes());
        out.extend_from_slice(payload);
        if payload.len() % 2 == 1 {
            out.push(0);
        }
        out
    }

    /// WAV sintético: formato 1 PCM ou 3 float, com um bloco
    /// LIST ímpar antes do data para exercitar o enchimento.
    fn make_wav(format: u16, channels: u16, sample_rate: u32, bits: u16, frames: usize) -> Vec<u8> {
        let block_align = channels * (bits / 8);
        let mut fmt = Vec::new();
        fmt.extend_from_slice(&format.to_le_bytes());
        fmt.extend_from_slice(&channels.to_le_bytes());
        fmt.extend_from_slice(&sample_rate.to_le_bytes());
        fmt.extend_from_slice(&(sample_rate * block_align as u32).to_le_bytes());
        fmt.extend_from_slice(&block_align.to_le_bytes());
        fmt.extend_from_slice(&bits.to_le_bytes());

        let mut audio = Vec::new();
        for frame in 0..frames {
            for _ in 0..channels {
                match (format, bits) {
                    (1, 16) => {
                        let v = if frame % 2 == 0 { 16_384i16 } else { -16_384 };
                        audio.extend_from_slice(&v.to_le_bytes());
                    }
                    (1, 24) => {
                        let v: i32 = if frame % 2 == 0 {
                            4_194_304
                        } else {
                            -4_194_304
                        };
                        audio.extend_from_slice(&v.to_le_bytes()[..3]);
                    }
                    (3, 32) => {
                        let v = if frame % 2 == 0 { 0.5f32 } else { -0.5 };
                        audio.extend_from_slice(&v.to_le_bytes());
                    }
                    _ => audio.extend(std::iter::repeat_n(0u8, (bits / 8) as usize)),
                }
            }
        }

        let mut body = Vec::new();
        body.extend_from_slice(b"WAVE");
        body.extend_from_slice(&chunk(b"fmt ", &fmt));
        body.extend_from_slice(&chunk(b"LIST", b"abc"));
        body.extend_from_slice(&chunk(b"data", &audio));
        let mut out = Vec::new();
        out.extend_from_slice(b"RIFF");
        out.extend_from_slice(&(body.len() as u32).to_le_bytes());
        out.extend_from_slice(&body);
        out
    }

    fn codes(warnings: &[AssetWarning]) -> Vec<&str> {
        warnings.iter().map(|w| w.code).collect()
    }

    #[test]
    fn ir_mono_pcm16_44100_1024_e_o_caso_conhecido() {
        let wav = make_wav(1, 1, 44_100, 16, 1_024);
        let asset = validate_ir("cab.wav", &wav).expect("IR válido");
        assert_eq!(asset.audio_format, "pcm16");
        assert_eq!(asset.channels, 1);
        assert_eq!(asset.sample_rate, 44_100);
        assert_eq!(asset.frames, 1_024);
        assert_eq!(asset.total_samples, 1_024);
        assert!((asset.duration_ms - 23.22).abs() < 0.1);
        assert!((asset.peak_amplitude - 0.5).abs() < 0.01);
        assert!(!asset.silent);
        assert!(asset.known_slot_compatible);
        assert!(!asset.pedal_acceptance_confirmed);
        assert_eq!(codes(&asset.warnings), ["pedal_acceptance_unconfirmed"]);
    }

    #[test]
    fn ir_fora_do_criterio_volta_valido_com_avisos() {
        // Estéreo float32 a 48 kHz com 4096 quadros: WAV
        // válido, fora do critério conhecido de slot.
        let wav = make_wav(3, 2, 48_000, 32, 4_096);
        let asset = validate_ir("cab.wav", &wav).expect("WAV válido");
        assert_eq!(asset.audio_format, "float32");
        assert_eq!(asset.frames, 4_096);
        assert_eq!(asset.total_samples, 8_192);
        assert!(!asset.known_slot_compatible);
        let found = codes(&asset.warnings);
        for expected in [
            "sample_rate_not_44100",
            "frames_exceed_known_slot_max",
            "stereo_slot_unconfirmed",
            "format_slot_unconfirmed",
            "pedal_acceptance_unconfirmed",
        ] {
            assert!(found.contains(&expected), "{expected} em {found:?}");
        }
        // PCM24 a 44,1 kHz com 2048 quadros bate o critério,
        // com aviso de formato e de comprimento da prévia.
        let wav = make_wav(1, 1, 44_100, 24, 2_048);
        let asset = validate_ir("cab.wav", &wav).expect("WAV válido");
        assert_eq!(asset.audio_format, "pcm24");
        assert!(asset.known_slot_compatible);
        let found = codes(&asset.warnings);
        assert!(found.contains(&"frames_above_preview_example"));
        assert!(found.contains(&"format_slot_unconfirmed"));
    }

    #[test]
    fn ir_estruturalmente_invalido_e_erro() {
        assert!(validate_ir("cab.wav", b"nao e wav").is_err());
        assert!(validate_ir("cab.wav", &[]).is_err());
        // Truncado: corta o fim do data.
        let wav = make_wav(1, 1, 44_100, 16, 1_024);
        assert!(validate_ir("cab.wav", &wav[..wav.len() - 100]).is_err());
        // Taxa, canais e bits fora do aceito.
        assert!(validate_ir("cab.wav", &make_wav(1, 1, 4_000, 16, 128)).is_err());
        assert!(validate_ir("cab.wav", &make_wav(1, 1, 192_000, 16, 128)).is_err());
        assert!(validate_ir("cab.wav", &make_wav(1, 3, 44_100, 16, 128)).is_err());
        assert!(validate_ir("cab.wav", &make_wav(1, 1, 44_100, 8, 128)).is_err());
        assert!(validate_ir("cab.wav", &make_wav(6, 1, 44_100, 16, 128)).is_err());
        // Data vazio e teto de 4 MiB.
        assert!(validate_ir("cab.wav", &make_wav(1, 1, 44_100, 16, 0)).is_err());
        assert!(validate_ir("cab.wav", &vec![0u8; MAX_ASSET_BYTES + 1]).is_err());
        // Silêncio é válido com aviso, não erro.
        let mut silent = make_wav(1, 1, 44_100, 16, 64);
        let tail = silent.len() - 128;
        silent[tail..].fill(0);
        let asset = validate_ir("cab.wav", &silent).expect("silêncio válido");
        assert!(asset.silent);
        assert_eq!(asset.rms_db, None);
        assert!(codes(&asset.warnings).contains(&"silent_ir"));
    }

    fn nam_json() -> Vec<u8> {
        let text = format!(
            r#"{{"version":"0.5.2","metadata":{{"name":"Amp de teste","gear_type":"amp","notes":"{}"}},"architecture":"WaveNet","config":{{"layers":[]}},"weights":[0.1,0.2,0.3],"sample_rate":48000}}"#,
            "x".repeat(160)
        );
        text.into_bytes()
    }

    #[test]
    fn amp_nam_json_com_campos_reconheciveis() {
        let asset = validate_amp("modelo.nam", &nam_json()).expect("amp válido");
        assert_eq!(asset.format, "nam_json");
        assert_eq!(asset.architecture.as_deref(), Some("WaveNet"));
        assert_eq!(asset.version.as_deref(), Some("0.5.2"));
        assert_eq!(asset.model_name.as_deref(), Some("Amp de teste"));
        assert_eq!(asset.gear_type.as_deref(), Some("amp"));
        assert_eq!(asset.sample_rate, Some(48_000.0));
        for field in ["version", "metadata", "architecture", "config", "weights"] {
            assert!(asset.recognized_fields.contains(&field), "{field}");
        }
        let found = codes(&asset.warnings);
        assert!(found.contains(&"sample_rate_not_44100"));
        // NAM não é prometido no firmware 96: é caminho do
        // 098 e fica só neste aparelho.
        assert!(found.contains(&"nam_firmware_098_path"));
        assert!(found.contains(&"stored_device_only"));
        assert_eq!(asset.model_format, "nam");
        assert_eq!(asset.firmware96_compatible, Some(false));
        assert_eq!(asset.minimum_firmware, Some("098"));
        assert_eq!(asset.compatibility, "firmware_098_path");
        assert!(asset.local_only);
        assert!(!asset.pedal_acceptance_confirmed);
        // O mesmo JSON com extensão .json também vale.
        assert!(validate_amp("modelo.json", &nam_json()).is_ok());
    }

    #[test]
    fn amp_binario_opaco_por_extensao_e_tamanho() {
        let binary: Vec<u8> = (0..256u32).map(|i| (i * 37 % 251) as u8).collect();
        for name in ["modelo.amp", "modelo.bin"] {
            let asset = validate_amp(name, &binary).expect("binário válido");
            assert_eq!(asset.format, "opaque_binary", "{name}");
            assert_eq!(asset.model_format, "unknown", "{name}");
            assert_eq!(asset.firmware96_compatible, None, "{name}");
            assert!(asset.local_only, "{name}");
            assert!(asset.recognized_fields.is_empty());
            assert!(codes(&asset.warnings).contains(&"opaque_binary_unverified"));
        }
        // .nam binário também é NAM: fora do firmware 96.
        let asset = validate_amp("modelo.nam", &binary).expect("binário válido");
        assert_eq!(asset.model_format, "nam");
        assert_eq!(asset.firmware96_compatible, Some(false));
        assert!(asset.local_only);
    }

    #[test]
    fn amp_invalido_e_erro() {
        assert!(validate_amp("modelo.nam", &[]).is_err());
        assert!(validate_amp("modelo.nam", &[7u8; MIN_AMP_BYTES - 1]).is_err());
        assert!(validate_amp("modelo.bin", &vec![7u8; MAX_ASSET_BYTES + 1]).is_err());
        assert!(validate_amp("modelo.wav", &vec![7u8; 256]).is_err());
        assert!(validate_amp("modelo", &vec![7u8; 256]).is_err());
        assert!(validate_amp("modelo.bin", &vec![0u8; 256]).is_err());
        // JSON quebrado e JSON sem campos do modelo.
        let broken = format!(
            "{{\"architecture\":\"WaveNet\",\"weights\":[{}",
            "1,".repeat(80)
        );
        assert!(validate_amp("modelo.nam", broken.as_bytes()).is_err());
        assert!(validate_amp("modelo.json", broken.as_bytes()).is_err());
        let foreign = format!("{{\"nome\":\"x\",\"notas\":\"{}\"}}", "y".repeat(160));
        assert!(validate_amp("modelo.json", foreign.as_bytes()).is_err());
        assert!(validate_amp("modelo.nam", foreign.as_bytes()).is_err());
        // WAV disfarçado de amp.
        let wav = make_wav(1, 1, 44_100, 16, 128);
        assert!(validate_amp("modelo.bin", &wav).is_err());
    }

    fn amp_binary(header: &[u8]) -> Vec<u8> {
        let mut out = header.to_vec();
        out.extend((0..256u32).map(|i| (i * 37 % 251) as u8));
        out
    }

    #[test]
    fn amp_am2_am3_no_fw96_am4_e_nam_so_no_aparelho() {
        // AM2 e AM3 pela extensão: caminho do firmware 96.
        for (name, format) in [("modelo.am2data", "am2"), ("modelo.am3data", "am3")] {
            let asset = validate_amp(name, &amp_binary(&[])).expect("amp válido");
            assert_eq!(asset.model_format, format, "{name}");
            assert_eq!(asset.firmware96_compatible, Some(true), "{name}");
            assert_eq!(asset.minimum_firmware, Some("96"), "{name}");
            assert_eq!(asset.compatibility, "compatible_firmware_96");
            assert!(!asset.local_only, "{name}");
            assert!(codes(&asset.warnings).contains(&"compatible_firmware_96"));
        }
        // Cabeçalho declara o formato mesmo em .bin genérico.
        let asset = validate_amp("modelo.bin", &amp_binary(b"AM3\0")).expect("amp válido");
        assert_eq!(asset.header_format, Some("am3"));
        assert_eq!(asset.model_format, "am3");
        assert_eq!(asset.firmware96_compatible, Some(true));
        // AM4 exige o 97: incompatível com o 96, só no aparelho.
        let asset = validate_amp("modelo.am4data", &amp_binary(b"AM4\0")).expect("amp válido");
        assert_eq!(asset.model_format, "am4");
        assert_eq!(asset.firmware96_compatible, Some(false));
        assert_eq!(asset.minimum_firmware, Some("97"));
        assert!(asset.local_only);
        let found = codes(&asset.warnings);
        assert!(found.contains(&"am4_requires_firmware_97"));
        assert!(found.contains(&"stored_device_only"));
        // Cabeçalho manda na extensão, com aviso da divergência.
        let asset = validate_amp("modelo.am4data", &amp_binary(b"AM3\0")).expect("amp válido");
        assert_eq!(asset.model_format, "am3");
        assert_eq!(asset.firmware96_compatible, Some(true));
        assert!(codes(&asset.warnings).contains(&"header_extension_mismatch"));
    }

    #[test]
    fn cab_cabecalho_nivel_e_int24() {
        let wav = make_wav(1, 1, 44_100, 16, 4);
        let cab = build_ir_cab_buffer("cab.wav", &wav, 75).expect("buffer CAB");
        assert_eq!(cab.buffer.len(), CAB_BUFFER_BYTES);
        assert_eq!(&cab.buffer[0..4], b"CAB\0");
        assert!(cab.buffer[4..18].iter().all(|b| *b == 0));
        assert_eq!(cab.buffer[18], 0x01);
        assert_eq!(cab.buffer[19], 75);
        // 0,5 em int24 é 0x400000, -0,5 é 0xC00000, little-endian.
        assert_eq!(&cab.buffer[20..23], &[0x00, 0x00, 0x40]);
        assert_eq!(&cab.buffer[23..26], &[0x00, 0x00, 0xC0]);
        assert!(cab.buffer[32..].iter().all(|b| *b == 0));
        assert_eq!(cab.samples, 4);
        assert!(!cab.truncated);
        assert_eq!(cab.source_rate, 44_100);
        assert!(build_ir_cab_buffer("cab.wav", &wav, 101).is_err());
        assert!(build_ir_cab_buffer("cab.wav", b"nao e wav", 50).is_err());
    }

    #[test]
    fn cab_truncamento_com_fade_e_aviso() {
        let wav = make_wav(1, 1, 44_100, 16, 2_000);
        let cab = build_ir_cab_buffer("cab.wav", &wav, CAB_DEFAULT_LEVEL).expect("buffer CAB");
        assert_eq!(cab.samples, CAB_MAX_SAMPLES);
        assert!(cab.truncated);
        assert!(codes(&cab.warnings).contains(&"truncated_to_1358_samples"));
        // Antes do fade a amplitude é cheia, no fim do fade é
        // zero e o resto do buffer é zero.
        let before_fade = 20 + (CAB_MAX_SAMPLES - CAB_FADE_SAMPLES - 1) * 3;
        assert_eq!(cab.buffer[before_fade + 2] & 0x7F, 0x40);
        let last = 20 + (CAB_MAX_SAMPLES - 1) * 3;
        assert_eq!(&cab.buffer[last..last + 3], &[0, 0, 0]);
        assert!(cab.buffer[20 + CAB_MAX_SAMPLES * 3..]
            .iter()
            .all(|b| *b == 0));
        // No meio do fade a magnitude já caiu.
        let mid_fade = 20 + (CAB_MAX_SAMPLES - CAB_FADE_SAMPLES / 2) * 3;
        assert!((cab.buffer[mid_fade + 2] & 0x7F) < 0x40);
    }

    #[test]
    fn cab_reamostragem_e_estereo_para_mono() {
        // 512 quadros a 22,05 kHz viram 1024 a 44,1 kHz.
        let wav = make_wav(1, 1, 22_050, 16, 512);
        let cab = build_ir_cab_buffer("cab.wav", &wav, 50).expect("buffer CAB");
        assert_eq!(cab.samples, 1_024);
        assert_eq!(cab.source_rate, 22_050);
        assert!(!cab.truncated);
        assert!(codes(&cab.warnings).contains(&"resampled_to_44100"));
        // 480 quadros a 48 kHz viram 441 a 44,1 kHz.
        let wav = make_wav(1, 1, 48_000, 16, 480);
        let cab = build_ir_cab_buffer("cab.wav", &wav, 50).expect("buffer CAB");
        assert_eq!(cab.samples, 441);
        // Estéreo vira mono com aviso, um quadro por amostra.
        let wav = make_wav(3, 2, 44_100, 32, 128);
        let cab = build_ir_cab_buffer("cab.wav", &wav, 50).expect("buffer CAB");
        assert_eq!(cab.samples, 128);
        assert_eq!(cab.source_channels, 2);
        assert!(codes(&cab.warnings).contains(&"stereo_downmixed_to_mono"));
        assert_eq!(&cab.buffer[20..23], &[0x00, 0x00, 0x40]);
    }

    #[test]
    fn validate_asset_despacha_por_tipo() {
        let wav = make_wav(1, 1, 44_100, 16, 1_024);
        let value = validate_asset("ir", "cab.wav", &wav).expect("ir");
        assert_eq!(value["kind"], "ir");
        assert_eq!(value["known_slot_compatible"], true);
        let value = validate_asset("amp", "modelo.nam", &nam_json()).expect("amp");
        assert_eq!(value["kind"], "amp");
        assert_eq!(value["format"], "nam_json");
        assert!(validate_asset("preset", "x.bin", &[1u8; 256]).is_err());
    }
}
