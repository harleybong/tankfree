//! Afinador do Tonka, cromático e por afinação, detecção de
//! pitch para violão e guitarra a partir do microfone do
//! celular, nunca do Bluetooth do pedal. Comportamento
//! portado do afinador do Toma.
//!
//! Método YIN: função de diferença com normalização cumulativa,
//! primeiro vale abaixo do limiar e interpolação parabólica.
//! É o caminho clássico robusto para corda dedilhada, onde o
//! segundo harmônico costuma ser mais forte que o fundamental
//! e autocorrelação simples erra a oitava. Silêncio e ruído
//! sem periodicidade devolvem None: o afinador nunca inventa
//! nota.

/// Faixa do afinador: do Mi grave do violão com folga para
/// afinações baixas até acima da primeira corda na 12ª casa.
pub const TUNER_MIN_HZ: f32 = 55.0;
pub const TUNER_MAX_HZ: f32 = 1_400.0;
/// Abaixo disto é silêncio ou chiado, não é corda.
pub const TUNER_RMS_GATE: f32 = 0.003;
/// Referência padrão do Lá.
pub const TUNER_A4_DEFAULT: f32 = 440.0;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct TunerReading {
    pub freq_hz: f32,
    /// Nota MIDI mais próxima na referência escolhida.
    pub midi: i32,
    /// Desvio da nota mais próxima, entre -50 e 50 cents.
    /// Negativo é grave, positivo é agudo.
    pub cents: f32,
    /// Confiança da periodicidade, 0 a 1.
    pub confidence: f32,
    pub rms_db: f32,
}

impl TunerReading {
    /// Afinado de verdade: dentro de 5 cents, o que o ouvido
    /// aceita como no ponto numa corda solta.
    pub fn in_tune(&self) -> bool {
        self.cents.abs() <= 5.0
    }
}

/// Uma afinação específica: seis cordas da grave para a aguda,
/// em notas MIDI e com o nome escrito do jeito da afinação
/// (E♭, não D♯, na afinação meio tom abaixo).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Tuning {
    pub id: &'static str,
    pub strings_midi: [i32; 6],
    pub strings_label: [&'static str; 6],
}

/// Afinações específicas do afinador. O modo cromático não
/// está aqui: ele é a ausência de afinação, nota mais próxima
/// sem corda alvo.
pub const TUNINGS: [Tuning; 6] = [
    Tuning {
        id: "padrao",
        strings_midi: [40, 45, 50, 55, 59, 64],
        strings_label: ["E2", "A2", "D3", "G3", "B3", "E4"],
    },
    Tuning {
        id: "meio-tom-abaixo",
        strings_midi: [39, 44, 49, 54, 58, 63],
        strings_label: ["E♭2", "A♭2", "D♭3", "G♭3", "B♭3", "E♭4"],
    },
    Tuning {
        id: "um-tom-abaixo",
        strings_midi: [38, 43, 48, 53, 57, 62],
        strings_label: ["D2", "G2", "C3", "F3", "A3", "D4"],
    },
    Tuning {
        id: "drop-d",
        strings_midi: [38, 45, 50, 55, 59, 64],
        strings_label: ["D2", "A2", "D3", "G3", "B3", "E4"],
    },
    Tuning {
        id: "dadgad",
        strings_midi: [38, 45, 50, 55, 57, 62],
        strings_label: ["D2", "A2", "D3", "G3", "A3", "D4"],
    },
    Tuning {
        id: "open-g",
        strings_midi: [38, 43, 50, 55, 59, 62],
        strings_label: ["D2", "G2", "D3", "G3", "B3", "D4"],
    },
];

/// Afinação pelo identificador estável usado na fronteira
/// JSON, por exemplo "padrao" e "drop-d". Identificadores
/// antigos de violão padrão e guitarra padrão migram para o
/// Padrão único. O modo cromático não tem afinação e devolve
/// None aqui.
pub fn tuning_by_id(id: &str) -> Option<&'static Tuning> {
    let id = match id {
        "violao-padrao" | "guitarra-padrao" => "padrao",
        other => other,
    };
    TUNINGS.iter().find(|tuning| tuning.id == id)
}

/// Referência de Lá que vale de verdade: a pedida quando
/// está entre 400 e 480 Hz, senão o padrão de 440 Hz.
pub fn effective_a4(a4_hz: f32) -> f32 {
    valid_a4(a4_hz)
}

fn valid_a4(a4_hz: f32) -> f32 {
    if a4_hz.is_finite() && (400.0..=480.0).contains(&a4_hz) {
        a4_hz
    } else {
        TUNER_A4_DEFAULT
    }
}

/// Frequência alvo de uma nota MIDI na referência escolhida.
pub fn midi_freq(midi: i32, a4_hz: f32) -> f32 {
    valid_a4(a4_hz) * 2f32.powf((midi - 69) as f32 / 12.0)
}

/// Desvio em cents contra a corda alvo, não contra o semitom
/// mais próximo: corda E tocada com alvo A mostra cerca de
/// -500 cents, e é isso que diz para onde apertar a tarraxa.
pub fn cents_against(freq_hz: f32, target_midi: i32, a4_hz: f32) -> f32 {
    if !freq_hz.is_finite() || freq_hz <= 0.0 {
        return 0.0;
    }
    1200.0 * (freq_hz / midi_freq(target_midi, a4_hz)).log2()
}

/// Leitura contra uma corda alvo da afinação escolhida.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct TargetReading {
    /// Índice da corda, 0 é a grave (sexta) e 5 a aguda.
    pub string_index: usize,
    pub target_midi: i32,
    pub target_label: &'static str,
    /// Desvio contra a corda alvo, com sinal.
    pub cents: f32,
}

impl TargetReading {
    pub fn in_tune(&self) -> bool {
        self.cents.abs() <= 5.0
    }
}

/// Corda mais próxima da afinação para a frequência tocada,
/// pelo menor desvio absoluto contra cada corda.
pub fn nearest_string(tuning: &Tuning, freq_hz: f32, a4_hz: f32) -> TargetReading {
    let mut best = TargetReading {
        string_index: 0,
        target_midi: tuning.strings_midi[0],
        target_label: tuning.strings_label[0],
        cents: cents_against(freq_hz, tuning.strings_midi[0], a4_hz),
    };
    for index in 1..6 {
        let cents = cents_against(freq_hz, tuning.strings_midi[index], a4_hz);
        if cents.abs() < best.cents.abs() {
            best = TargetReading {
                string_index: index,
                target_midi: tuning.strings_midi[index],
                target_label: tuning.strings_label[index],
                cents,
            };
        }
    }
    best
}

/// Avalia a frequência na afinação: corda alvo escolhida pela
/// pessoa quando `selected` vem, senão detecção automática da
/// corda mais próxima.
pub fn assess_tuning(
    tuning: &Tuning,
    freq_hz: f32,
    selected: Option<usize>,
    a4_hz: f32,
) -> TargetReading {
    match selected {
        Some(index) if index < 6 => TargetReading {
            string_index: index,
            target_midi: tuning.strings_midi[index],
            target_label: tuning.strings_label[index],
            cents: cents_against(freq_hz, tuning.strings_midi[index], a4_hz),
        },
        _ => nearest_string(tuning, freq_hz, a4_hz),
    }
}

/// Nome da nota com sustenido e oitava, igual nos três
/// idiomas: C, C♯, D, e assim por diante.
pub fn note_name(midi: i32) -> (String, i32) {
    const NAMES: [&str; 12] = [
        "C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B",
    ];
    let index = midi.rem_euclid(12) as usize;
    let octave = midi.div_euclid(12) - 1;
    (NAMES[index].to_string(), octave)
}

/// Detecta o pitch de uma janela mono. Janela ideal: cerca de
/// 8192 amostras a 44,1 kHz, o bastante para o Mi grave com
/// vários períodos e curta o bastante para responder rápido.
pub fn detect_pitch(samples: &[f32], sample_rate: u32, a4_hz: f32) -> Option<TunerReading> {
    if sample_rate == 0 || samples.len() < 2048 {
        return None;
    }
    let a4 = valid_a4(a4_hz);
    let mean = samples.iter().sum::<f32>() / samples.len() as f32;
    let window: Vec<f32> = samples.iter().map(|s| s - mean).collect();
    let rms = (window.iter().map(|s| s * s).sum::<f32>() / window.len() as f32).sqrt();
    if !rms.is_finite() || rms < TUNER_RMS_GATE {
        return None;
    }
    let sr = sample_rate as f32;
    let lag_min = ((sr / TUNER_MAX_HZ).floor() as usize).max(2);
    let lag_max = ((sr / TUNER_MIN_HZ).ceil() as usize).min(window.len() / 2);
    if lag_max <= lag_min + 2 {
        return None;
    }
    // Função de diferença YIN sobre a parte comum da janela.
    let span = window.len() - lag_max;
    let mut diff = vec![0.0f32; lag_max + 1];
    for (lag, slot) in diff.iter_mut().enumerate().take(lag_max + 1).skip(1) {
        let mut sum = 0.0f32;
        for j in 0..span {
            let d = window[j] - window[j + lag];
            sum += d * d;
        }
        *slot = sum;
    }
    // Normalização pela média cumulativa: vale fundo perto de
    // zero é periodicidade forte naquele atraso.
    let mut cmndf = vec![1.0f32; lag_max + 1];
    let mut running = 0.0f32;
    for lag in 1..=lag_max {
        running += diff[lag];
        cmndf[lag] = if running > 0.0 {
            diff[lag] * lag as f32 / running
        } else {
            1.0
        };
    }
    // Primeiro vale abaixo do limiar, descendo até o fundo
    // local: é o que segura a oitava certa com harmônico forte.
    const THRESHOLD: f32 = 0.12;
    let mut chosen: Option<usize> = None;
    let mut lag = lag_min;
    while lag <= lag_max {
        if cmndf[lag] < THRESHOLD {
            while lag < lag_max && cmndf[lag + 1] < cmndf[lag] {
                lag += 1;
            }
            chosen = Some(lag);
            break;
        }
        lag += 1;
    }
    let lag = match chosen {
        Some(lag) => lag,
        None => {
            // Sem vale convincente, só aceita o mínimo global
            // se ele ainda for periódico de verdade. Ruído e
            // acorde embolado caem fora aqui.
            let (best, value) = cmndf[lag_min..=lag_max].iter().enumerate().fold(
                (lag_min, f32::MAX),
                |(bl, bv), (i, v)| {
                    if *v < bv {
                        (lag_min + i, *v)
                    } else {
                        (bl, bv)
                    }
                },
            );
            if value > 0.25 {
                return None;
            }
            best
        }
    };
    // Interpolação parabólica no fundo do vale, precisão de
    // fração de amostra para o cents não pular de 5 em 5.
    let refined = if lag > 0 && lag < lag_max {
        let (a, b, c) = (cmndf[lag - 1], cmndf[lag], cmndf[lag + 1]);
        let denom = a - 2.0 * b + c;
        if denom.abs() > f32::EPSILON {
            lag as f32 + 0.5 * (a - c) / denom
        } else {
            lag as f32
        }
    } else {
        lag as f32
    };
    if refined <= 0.0 {
        return None;
    }
    let freq_hz = sr / refined;
    if !(TUNER_MIN_HZ * 0.94..=TUNER_MAX_HZ * 1.06).contains(&freq_hz) {
        return None;
    }
    let midi_float = 69.0 + 12.0 * (freq_hz / a4).log2();
    let midi = midi_float.round() as i32;
    let cents = (midi_float - midi as f32) * 100.0;
    Some(TunerReading {
        freq_hz,
        midi,
        cents,
        confidence: (1.0 - cmndf[lag]).clamp(0.0, 1.0),
        rms_db: 20.0 * rms.log10(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tone(freq: f32, seconds: f32, harmonics: &[(f32, f32)]) -> Vec<f32> {
        let sr = 44_100.0f32;
        let n = (sr * seconds) as usize;
        (0..n)
            .map(|i| {
                let t = i as f32 / sr;
                // Decaimento de corda dedilhada.
                let decay = (-t * 2.0).exp();
                harmonics
                    .iter()
                    .map(|(mult, amp)| amp * (2.0 * std::f32::consts::PI * freq * mult * t).sin())
                    .sum::<f32>()
                    * 0.3
                    * decay
            })
            .collect()
    }

    fn cents_off(reading: &TunerReading, freq: f32) -> f32 {
        1200.0 * (reading.freq_hz / freq).log2()
    }

    #[test]
    fn cordas_soltas_do_violao() {
        for (freq, name) in [
            (82.41, "E"),
            (110.0, "A"),
            (146.83, "D"),
            (196.0, "G"),
            (246.94, "B"),
            (329.63, "E"),
        ] {
            let samples = tone(freq, 0.25, &[(1.0, 1.0), (2.0, 0.6), (3.0, 0.3)]);
            let reading = detect_pitch(&samples, 44_100, 440.0)
                .unwrap_or_else(|| panic!("sem leitura para {freq} Hz"));
            assert_eq!(note_name(reading.midi).0, name, "{freq} Hz");
            assert!(
                cents_off(&reading, freq).abs() < 6.0,
                "{freq} Hz desviou {} cents",
                cents_off(&reading, freq)
            );
            assert!(reading.in_tune(), "{freq} Hz deveria estar afinado");
        }
    }

    #[test]
    fn harmonico_mais_forte_que_o_fundamental_nao_erra_a_oitava() {
        // Corda grave de verdade: segundo harmônico acima do
        // fundamental. Autocorrelação simples leria 164,8 Hz.
        let samples = tone(
            82.41,
            0.25,
            &[(1.0, 0.5), (2.0, 1.0), (3.0, 0.7), (4.0, 0.4)],
        );
        let reading = detect_pitch(&samples, 44_100, 440.0).expect("leitura");
        assert_eq!(note_name(reading.midi).0, "E");
        assert!(
            cents_off(&reading, 82.41).abs() < 8.0,
            "{}",
            reading.freq_hz
        );
    }

    #[test]
    fn desafinado_mostra_o_desvio_com_sinal() {
        let sharp = 110.0 * 2f32.powf(25.0 / 1200.0);
        let samples = tone(sharp, 0.25, &[(1.0, 1.0), (2.0, 0.5)]);
        let reading = detect_pitch(&samples, 44_100, 440.0).expect("leitura");
        assert_eq!(note_name(reading.midi).0, "A");
        assert!((reading.cents - 25.0).abs() < 6.0, "{}", reading.cents);
        assert!(!reading.in_tune());
        let flat = 110.0 * 2f32.powf(-30.0 / 1200.0);
        let samples = tone(flat, 0.25, &[(1.0, 1.0), (2.0, 0.5)]);
        let reading = detect_pitch(&samples, 44_100, 440.0).expect("leitura");
        assert!((reading.cents + 30.0).abs() < 6.0, "{}", reading.cents);
    }

    #[test]
    fn referencia_a4_ajustavel_muda_o_cents() {
        let samples = tone(442.0, 0.25, &[(1.0, 1.0), (2.0, 0.5)]);
        let at_440 = detect_pitch(&samples, 44_100, 440.0).expect("leitura");
        assert!((at_440.cents - 7.85).abs() < 4.0, "{}", at_440.cents);
        let at_442 = detect_pitch(&samples, 44_100, 442.0).expect("leitura");
        assert!(at_442.cents.abs() < 4.0, "{}", at_442.cents);
        assert!(at_442.in_tune());
    }

    #[test]
    fn silencio_e_ruido_nao_inventam_nota() {
        assert!(detect_pitch(&vec![0.0; 8192], 44_100, 440.0).is_none());
        // Chiado baixo, nível do ruído de fundo medido dele.
        let mut seed = 12345u32;
        let noise: Vec<f32> = (0..8192)
            .map(|_| {
                seed = seed.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                ((seed >> 16) as f32 / 32768.0 - 1.0) * 0.0002
            })
            .collect();
        assert!(detect_pitch(&noise, 44_100, 440.0).is_none());
        // Ruído alto sem periodicidade também não vira nota.
        let loud: Vec<f32> = noise.iter().map(|s| s * 500.0).collect();
        assert!(detect_pitch(&loud, 44_100, 440.0).is_none());
        // Janela curta demais não lê.
        assert!(detect_pitch(&tone(110.0, 0.02, &[(1.0, 1.0)]), 44_100, 440.0).is_none());
    }
    #[test]
    fn cada_afinacao_tem_as_cordas_certas() {
        let expected: [(&str, [i32; 6], [&str; 6]); 6] = [
            (
                "padrao",
                [40, 45, 50, 55, 59, 64],
                ["E2", "A2", "D3", "G3", "B3", "E4"],
            ),
            (
                "meio-tom-abaixo",
                [39, 44, 49, 54, 58, 63],
                ["E♭2", "A♭2", "D♭3", "G♭3", "B♭3", "E♭4"],
            ),
            (
                "um-tom-abaixo",
                [38, 43, 48, 53, 57, 62],
                ["D2", "G2", "C3", "F3", "A3", "D4"],
            ),
            (
                "drop-d",
                [38, 45, 50, 55, 59, 64],
                ["D2", "A2", "D3", "G3", "B3", "E4"],
            ),
            (
                "dadgad",
                [38, 45, 50, 55, 57, 62],
                ["D2", "A2", "D3", "G3", "A3", "D4"],
            ),
            (
                "open-g",
                [38, 43, 50, 55, 59, 62],
                ["D2", "G2", "D3", "G3", "B3", "D4"],
            ),
        ];
        assert_eq!(TUNINGS.len(), expected.len());
        for (tuning, (id, midi, labels)) in TUNINGS.iter().zip(expected) {
            assert_eq!(tuning.id, id);
            assert_eq!(tuning.strings_midi, midi, "{id}");
            assert_eq!(tuning.strings_label, labels, "{id}");
            // Grave para aguda, sempre subindo.
            assert!(midi.windows(2).all(|w| w[0] < w[1]), "{id}");
            // Cada corda solta, na frequência exata, é a corda
            // mais próxima dela mesma e está afinada.
            for (index, note) in midi.iter().enumerate() {
                let freq = midi_freq(*note, 440.0);
                let auto = nearest_string(tuning, freq, 440.0);
                assert_eq!(auto.string_index, index, "{id} corda {index}");
                assert!(auto.cents.abs() < 0.01, "{id} corda {index}");
                assert!(auto.in_tune());
            }
        }
        // Frequências conhecidas das cordas soltas padrão.
        assert!((midi_freq(40, 440.0) - 82.41).abs() < 0.05);
        assert!((midi_freq(45, 440.0) - 110.0).abs() < 0.01);
        assert!((midi_freq(64, 440.0) - 329.63).abs() < 0.05);
        assert!((midi_freq(38, 440.0) - 73.42).abs() < 0.05);
    }

    #[test]
    fn cents_e_contra_a_corda_alvo_nao_contra_o_semitom() {
        let tuning = &TUNINGS[0];
        // E grave 30 cents agudo, alvo na corda A: o desvio é
        // -470 contra o alvo, não +30 do semitom mais próximo.
        let freq = midi_freq(40, 440.0) * 2f32.powf(30.0 / 1200.0);
        let target = assess_tuning(tuning, freq, Some(1), 440.0);
        assert_eq!(target.target_label, "A2");
        assert!((target.cents + 470.0).abs() < 0.5, "{}", target.cents);
        assert!(!target.in_tune());
        // Com alvo na própria corda, +30 e grave/agudo certos.
        let own = assess_tuning(tuning, freq, Some(0), 440.0);
        assert!((own.cents - 30.0).abs() < 0.5);
        let flat = midi_freq(55, 440.0) * 2f32.powf(-42.0 / 1200.0);
        let g = assess_tuning(tuning, flat, Some(3), 440.0);
        assert_eq!(g.target_label, "G3");
        assert!((g.cents + 42.0).abs() < 0.5);
        // Dentro de 5 cents é afinado, fora não.
        let near = midi_freq(59, 440.0) * 2f32.powf(4.0 / 1200.0);
        assert!(assess_tuning(tuning, near, Some(4), 440.0).in_tune());
        let off = midi_freq(59, 440.0) * 2f32.powf(9.0 / 1200.0);
        assert!(!assess_tuning(tuning, off, Some(4), 440.0).in_tune());
    }

    #[test]
    fn automatico_acha_a_corda_mais_proxima_da_afinacao() {
        // Drop D: D grave desafinado para baixo continua sendo
        // a sexta corda, não a quarta.
        let drop_d = &TUNINGS[3];
        let freq = midi_freq(38, 440.0) * 2f32.powf(-35.0 / 1200.0);
        let auto = assess_tuning(drop_d, freq, None, 440.0);
        assert_eq!(auto.string_index, 0);
        assert_eq!(auto.target_label, "D2");
        assert!((auto.cents + 35.0).abs() < 0.5);
        // Meio tom abaixo: E♭ tocado no ponto é a sexta corda
        // dessa afinação, com nome em bemol.
        let half = &TUNINGS[1];
        let auto = assess_tuning(half, midi_freq(39, 440.0), None, 440.0);
        assert_eq!(auto.target_label, "E♭2");
        assert!(auto.in_tune());
        // DADGAD e Open G compartilham cordas mas a automática
        // respeita a afinação escolhida: A3 só existe no DADGAD.
        let a3 = midi_freq(57, 440.0);
        assert_eq!(assess_tuning(&TUNINGS[4], a3, None, 440.0).string_index, 4);
        let open_g = assess_tuning(&TUNINGS[5], a3, None, 440.0);
        assert_ne!(open_g.target_label, "A3");
        // Corda escolhida fora da faixa cai para automática,
        // nunca quebra.
        let fallback = assess_tuning(drop_d, midi_freq(45, 440.0), Some(9), 440.0);
        assert_eq!(fallback.string_index, 1);
    }

    #[test]
    fn referencia_a4_muda_o_alvo_da_corda() {
        let tuning = &TUNINGS[0];
        // A corda A afinada com A4 em 442 está no ponto nessa
        // referência e aguda com A4 em 440.
        let a_string = midi_freq(45, 442.0);
        assert!(assess_tuning(tuning, a_string, Some(1), 442.0).in_tune());
        let at_440 = assess_tuning(tuning, a_string, Some(1), 440.0);
        assert!((at_440.cents - 7.85).abs() < 0.5, "{}", at_440.cents);
        // Referência inválida volta para 440 sem inventar alvo.
        assert!((midi_freq(69, f32::NAN) - 440.0).abs() < 0.01);
    }

    #[test]
    fn extremos_da_faixa_e_identificadores() {
        // 55 Hz e 1400 Hz são os extremos declarados da faixa.
        for freq in [55.0, 1_400.0] {
            let samples = tone(freq, 0.25, &[(1.0, 1.0), (2.0, 0.4)]);
            let reading = detect_pitch(&samples, 44_100, 440.0)
                .unwrap_or_else(|| panic!("sem leitura para {freq} Hz"));
            assert!(
                cents_off(&reading, freq).abs() < 10.0,
                "{freq} Hz desviou {} cents",
                cents_off(&reading, freq)
            );
        }
        assert_eq!(tuning_by_id("drop-d").map(|t| t.strings_midi[0]), Some(38));
        // Seleção antiga migra para o Padrão único.
        for legacy in ["violao-padrao", "guitarra-padrao"] {
            assert_eq!(tuning_by_id(legacy).map(|t| t.id), Some("padrao"));
        }
        assert!(tuning_by_id("cromatico").is_none());
        assert!(tuning_by_id("inexistente").is_none());
        assert_eq!(effective_a4(442.0), 442.0);
        assert_eq!(effective_a4(0.0), TUNER_A4_DEFAULT);
        assert_eq!(effective_a4(f32::NAN), TUNER_A4_DEFAULT);
    }
}
