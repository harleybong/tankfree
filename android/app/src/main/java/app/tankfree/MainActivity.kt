package app.tankfree

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tonka, editor do Tank-G v2 em português, inglês e espanhol.
 * Antes se chamava TankFree: pacote, assinatura e dados guardados
 * continuam os mesmos, só o nome visível mudou.
 *
 * Duas interfaces aprovadas, escolha nos Ajustes guardada neste
 * aparelho, trocando na hora sem perder estado nem conexão.
 * Padrão inicial declarado: Palco limpo, que abre clara, cinza
 * quente arejado, cartões planos e vermelho vivo como único
 * destaque, idêntica à prévia C. A outra é a Focada, idêntica à
 * prévia F: preto e vermelho contido, cadeia em linha, um bloco
 * em foco por vez e Salvar e Desfazer só com alteração. As duas
 * têm claro, escuro e preto OLED, parâmetros completos
 * retráteis com estado lembrado, barra inteligente animada,
 * desconectado Conectar, Afinador e Ajustes, conectado Pedal,
 * Presets, Biblioteca, Afinador e Ajustes, e X visível em
 * todo diálogo. O afinador tem aba própria, com afinações,
 * referência A4 e cordas alvo, escutando só o microfone
 * interno do celular enquanto a aba estiver aberta.
 *
 * Sem pedal conectado e sem leitura anterior, a tela inicial é o
 * cartão honesto de conexão, sem preset inventado. Com leitura
 * anterior salva, mostra o último preset lido marcado como
 * memória. A demonstração só abre por botão explícito em Ajustes.
 * Conectar e ler são um fluxo só: abrir o app reconecta no
 * último pedal e lê sozinho, e o botão Reconectar da tela Pedal
 * faz o mesmo. O botão em Ajustes é só diagnóstico para reler.
 * Editar conectado manda o ajuste ao vivo ao pedal, marcado como
 * alterado até gravar. Gravar guarda backup dos 36 antes, grava
 * um preset por vez com leitura de volta byte a byte e só então
 * faz o commit, na sequência provada nas fontes.
 *
 * Em janela larga, a partir de 600dp de largura, a mesma identidade
 * vira interface de tablet: trilho lateral de navegação, duas
 * colunas na aba Pedal e grades largas nas outras abas. A detecção
 * é pela largura da janela, não pelo modelo, então vale para
 * qualquer tablet e para janela dividida, sem travar orientação.
 *
 * No celular a navegação é uma barra flutuante: pílula preta de
 * vidro fosco, solta das bordas e de baixo, com sombra, borda
 * vermelha discreta, ícone e nome em cada aba e a ativa em
 * vermelho. O conteúdo ganha respiro embaixo para nada ficar
 * escondido atrás da barra.
 */
class MainActivity : Activity() {

    // Duas interfaces aprovadas. Padrão inicial: Palco limpo,
    // abrindo clara. Quem já usava o app mantém o modo escuro
    // ou OLED que tinha escolhido antes da renomeação.
    // Preferências abertas uma vez e reusadas: antes cada uso
    // chamava getSharedPreferences de novo, dezenas de vezes
    // por redesenho da Biblioteca e dos Ajustes.
    private val prefs by lazy {
        getSharedPreferences("tankfree", MODE_PRIVATE)
    }

    // Expressões do diagnóstico e de nome de arquivo compiladas
    // uma vez, não a cada linha nem a cada exportação.
    private val diagSpaceRegex = Regex("\\s+")
    private val diagShortUuidRegex =
        Regex("0000([0-9a-fA-F]{4})-0000-1000-8000-00805f9b34fb")
    private val diagUuidRegex =
        Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private val diagHexRegex = Regex("\\b[0-9a-fA-F]{32,}\\b")
    private val diagPresetReplyRegex =
        Regex("Resposta de preset guardado ([0-9]+) de 36: .*")
    private val diagReplyRegex =
        Regex("Resposta de (.+): ([0-9]+) bytes em ([0-9]+) notificações\\.")
    private val firmwareSuffixRegex = Regex("_([0-9]+)$")
    private val fileSlugRegex = Regex("[^a-z0-9]+")

    private var interfaceMode = "palco"
    private var appearance = "claro"
    private val focada: Boolean get() = interfaceMode == "focada"
    private val oled: Boolean get() = appearance == "oled"
    private val lightTheme: Boolean get() = appearance == "claro"

    private data class Palette(
        val bg: Int,
        val bgTop: Int,
        val card: Int,
        val card2: Int,
        val line: Int,
        val tx: Int,
        val sub: Int,
        val mut: Int,
        val faint: Int,
        val red: Int,
        val redSoft: Int,
        val redPale: Int,
        val bar: Int,
    )

    private fun c(hex: String): Int = Color.parseColor(hex)

    // Cores exatas das prévias aprovadas C e F, nos três temas.
    // A paleta fica em cache por interface e aparência: antes
    // cada acesso remontava a paleta com parse de cor, e um
    // redesenho acessa dezenas de vezes.
    private var cachedPalette: Palette? = null
    private var cachedPaletteKey = ""

    private val pal: Palette
        get() {
            val key = interfaceMode + "/" + appearance
            val cached = cachedPalette
            if (cached != null && cachedPaletteKey == key) return cached
            val built = buildPalette()
            cachedPalette = built
            cachedPaletteKey = key
            return built
        }

    private fun buildPalette(): Palette = when {
            focada && oled -> Palette(
                c("#000000"), c("#000000"), c("#000000"), c("#0A0A0A"),
                c("#2C2C2C"), c("#FFFFFF"), c("#E8E8E8"), c("#C9C9C9"),
                c("#ABABAB"), c("#E63946"), c("#FF5A68"), c("#FFB3BA"),
                Color.argb(235, 0, 0, 0),
            )
            focada && lightTheme -> Palette(
                c("#F6F2F2"), c("#F3E2E2"), c("#FFFFFF"), c("#FFFFFF"),
                c("#E3D8D8"), c("#221418"), c("#4A343C"), c("#6E5A60"),
                c("#8A757C"), c("#D92B3A"), c("#B81F30"), c("#8F1D29"),
                Color.argb(235, 255, 255, 255),
            )
            focada -> Palette(
                c("#141114"), c("#2A1214"), c("#211B20"), c("#2A2228"),
                c("#332A31"), c("#FFF5F5"), c("#E8D9DC"), c("#B8A8AD"),
                c("#A08B91"), c("#E63946"), c("#FF5A68"), c("#FFB3BA"),
                Color.argb(235, 34, 27, 32),
            )
            oled -> Palette(
                c("#000000"), c("#000000"), c("#050505"), c("#0A0A0A"),
                c("#333333"), c("#FFFFFF"), c("#EDEDED"), c("#D6D6D6"),
                c("#ABABAB"), c("#E0232E"), c("#FF6B74"), c("#FFB3BA"),
                Color.argb(240, 0, 0, 0),
            )
            lightTheme -> Palette(
                c("#F4F2EF"), c("#F4F2EF"), c("#FFFFFF"), c("#FFFFFF"),
                c("#E3DED6"), c("#26221F"), c("#4A443D"), c("#6F6A61"),
                c("#756E63"), c("#E0232E"), c("#B81F30"), c("#8F1D29"),
                Color.argb(240, 255, 255, 255),
            )
            else -> Palette(
                c("#242220"), c("#242220"), c("#2E2C29"), c("#33312D"),
                c("#45423D"), c("#F5F2EE"), c("#DDD6CB"), c("#C4BEB4"),
                c("#A39B8E"), c("#E0232E"), c("#FF6B74"), c("#FFB3BA"),
                Color.argb(240, 43, 41, 38),
            )
        }

    private val paper: Int get() = pal.tx
    private val red: Int get() = pal.red
    private val redSoft: Int get() = pal.redSoft
    private val redPale: Int get() = pal.redPale
    private val muted: Int get() = pal.mut
    private val subText: Int get() = pal.sub
    private val cardLine: Int get() = pal.line
    private val blockBg: Int get() = pal.card
    private val altBg: Int get() = pal.card2
    private val altStroke: Int? get() = pal.line
    // Cinza legível sobre qualquer fundo, para ícone e nome das
    // abas inativas nunca sumirem, no claro, escuro e OLED.
    private val navInactive: Int get() = pal.mut

    // Bloco em foco da interface Focada e parâmetros retráteis
    // com estado lembrado por interface.
    private var focusBlock = 1
    private var paramsOpenPalco = true
    private var paramsOpenFocada = false
    private var animateNextRender = false
    private var prevNavIds: Set<String> = emptySet()

    // Idioma da interface: sistema, pt, en ou es, guardado
    // neste aparelho e aplicado na hora com um redesenho, sem
    // perder estado nem cair a conexão com o pedal.
    private var languageChoice = "sistema"

    private var tab = "Pedal"
    private val tabHistory = mutableListOf<String>()

    /** De onde veio o preset na tela, para nunca fingir conexão. */
    private enum class Source { DESCONECTADO, MEMORIA, DEMO, PEDAL, BIBLIOTECA }

    private var source = Source.DESCONECTADO
    private val demo: Boolean get() = source == Source.DEMO
    private var presetName = ""
    private var slotIndex = 6
    private var presetBytes = IntArray(21)

    /** Bytes como vieram do pedal ou da biblioteca, para o
     * estado alterado e o desfazer local antes de gravar. */
    private var originalBytes: IntArray? = null
    private var bankPresets: List<IntArray?>? = null
    private var bankWarning: String? = null
    private var identity = ""
    private var bleState = "Desconectado"
    private var lastReadAt = 0L
    private var lastWriteAt = 0L
    private var lastReadMs = 0L
    private var diagnosticSaveScheduled = false
    private var logRenderScheduled = false
    private var pendingLiveAfterRead = false
    private var draggingControl = false
    private var renderPending = false
    private var renderPosted = false
    private var renderFailed = false
    private var lastLiveToastAt = 0L
    private var pendingLedAfterRead = false

    // Diagnóstico compacto, igual ao padrão dos outros apps:
    // linhas curtas guardadas só neste aparelho, no máximo as
    // últimas 200, detalhe recolhível nos Ajustes e botão de
    // limpar que apaga da tela e do aparelho. Nada disso ocupa
    // a tela Pedal.
    private val diagnosticLines = mutableListOf<String>()
    private var diagnosticOpen = false
    private var crashDialogShown = false

    // Reconexão no último pedal: nome e endereço guardados só
    // neste aparelho, opção ligada por padrão nos Ajustes.
    private var autoReconnect = true
    private var lastPedalName = ""
    private var lastPedalAddress = ""
    private var reconnecting = false
    private var permissionNeeded = false
    private var readingPedal = false
    private var writingPedal = false
    private var bypassOn = false
    private var loopbackOn: Boolean? = null

    // Toque duplo num bloco liga e desliga a modificação, nas
    // duas interfaces. Gate e Cab desligam zerando o valor, e o
    // último valor diferente de zero fica guardado para voltar.
    private val blockDoubleTap = DoubleTapTracker()
    private var lastGateValue = 15
    private var lastCabValue = 1

    // Nomes locais dos presets, bônus nosso guardado só neste
    // aparelho, por slot. O pedal não guarda nome nenhum.
    private val localNames = mutableMapOf<Int, String>()
    private var dropRetryUsed = false

    // Estado real guardado ao entrar na demonstração, para sair
    // dela voltar exatamente ao que estava na tela.
    private var preDemoSource: Source? = null
    private var preDemoName = ""
    private var preDemoSlot = 6
    private var preDemoBytes: IntArray? = null
    private var preDemoOriginal: IntArray? = null
    private var preDemoBank: List<IntArray?>? = null
    private var preDemoBankWarning: String? = null

    // APK já baixado esperando instalar. Guardado nas preferências
    // com versão e tamanho, não só na memória: se o processo
    // morrer na tela de permissão do Android ou o instalador não
    // abrir, o botão Instalar continua visível nos Ajustes e nada
    // baixa de novo enquanto o arquivo estiver íntegro.
    private var pendingInstallFile: File? = null
    private var pendingInstallVersion: String? = null
    private var pendingInstallSize: Long = 0L
    private var awaitingInstallPermission = false
    private var destroying = false

    private lateinit var ble: BleClient
    private var root: FrameLayout? = null

    private val reqImport = 41
    private val reqExport = 42
    private val reqBlePerms = 43
    private val reqImportIr = 44
    private val reqImportAmp = 45
    private val reqMicPerm = 46

    // Afinador em aba própria. Só escuta com a aba aberta e só
    // pelo microfone interno do celular. Afinação escolhida e
    // referência A4 ficam guardadas neste aparelho. A corda
    // fixa vale na sessão: toque fixa, toque de novo volta
    // para a detecção automática.
    private var tunerMic: TunerMic? = null
    private var tunerMode = TunerLogic.DEFAULT_ID
    private var tunerA4 = TunerLogic.A4_DEFAULT
    private var tunerNote = ""
    private var tunerTargetLabel = ""
    private var tunerFreq = 0.0
    private var tunerCents = 0.0
    private var tunerHeard = false
    private var tunerInTune = false
    private var tunerSelectedString = -1
    private var tunerAutoString = -1
    private var tunerError = ""
    private var tunerPermissionAsked = false
    private var tunerViews: TunerViews? = null
    private var lastRenderedTab = ""

    private class TunerViews(
        val state: TextView,
        val note: TextView,
        val freq: TextView,
        val cents: TextView,
        val meter: TunerMeterView,
        val strings: List<View>,
        val stringNames: List<TextView>,
        val stringLabels: List<TextView>,
        val chips: List<TextView>,
        val a4Value: TextView,
        val permissionCard: View,
        val tuneCard: View,
        val retryButton: View,
    )

    // Envio de IR em andamento, com cancelamento entre blocos.
    @Volatile
    private var libraryQuery = ""
    private var cachedLibraryRaw: String? = null
    private var cachedLibrary: JSONArray? = null
    private var cachedBackupsRaw: String? = null
    private var cachedBackups: JSONArray? = null
    private var irSendCancelled = false
    private var irSending = false
    private var pendingExportText: String? = null
    private var pendingExportBytes: ByteArray? = null
    private var pendingExportIsBank = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            onCreateInternal(savedInstanceState)
        } catch (e: Throwable) {
            // Abertura nunca fecha sem dizer o motivo: a falha
            // fica gravada e a tela de segurança aparece, em vez
            // de tocar no ícone e o app sumir na hora.
            try {
                CrashCapture.install(this)
                val report = DiagnosticGuard.formatRenderFailure(
                    versionName = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE,
                    atMillis = System.currentTimeMillis(),
                    stage = "abertura da tela",
                    tab = tab,
                    language = languageChoice,
                    interfaceMode = interfaceMode,
                    error = e,
                )
                CrashCapture.saveRenderFailure(report, "abertura da tela")
            } catch (_: Throwable) {
            }
            try {
                val column = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(28), dp(48), dp(28), dp(28))
                }
                column.addView(
                    TextView(this).apply {
                        text = "Algo falhou ao abrir o Tonka. O " +
                            "motivo ficou guardado no " +
                            "diagnóstico. Feche e abra de novo."
                        textSize = 16f
                        gravity = Gravity.CENTER
                    },
                )
                setContentView(column)
            } catch (_: Throwable) {
            }
        }
    }

    private fun onCreateInternal(savedInstanceState: Bundle?) {
        CrashCapture.install(this)
        CrashCapture.breadcrumb("abertura da tela")
        // Interface e aparência: padrão inicial Palco limpo
        // clara. Quem tinha modo escuro ou OLED guardado da
        // versão anterior mantém a escolha, sem susto.
        interfaceMode = prefs.safeString("interface", "palco")
            ?.takeIf { it in setOf("palco", "focada") } ?: "palco"
        appearance = prefs.safeString("aparencia", null)
            ?.takeIf { it in setOf("claro", "escuro", "oled") }
            ?: when (prefs.safeString("modo_escuro", null)) {
                "oled" -> "oled"
                "normal" -> "escuro"
                else -> "claro"
            }
        // Preferência antiga removida na 2.5.3, saneada na abertura.
        prefs.edit().remove("liquid_glass").apply()
        paramsOpenPalco = prefs.safeBoolean("parametros_palco", true)
        paramsOpenFocada = prefs.safeBoolean("parametros_focada", false)
        focusBlock = (prefs.safeLong("bloco_foco", 1L).toInt())
            .coerceIn(0, 5)
        languageChoice = prefs.safeString("idioma", "sistema")
            ?.takeIf { it in setOf("sistema", "pt", "en", "es") }
            ?: "sistema"
        I18n.resolve(languageChoice, systemLanguage())
        tunerMode = TunerLogic.sanitizeId(
            prefs.safeString("afinador_modo", null),
        )
        tunerA4 = TunerLogic.sanitizeA4(
            prefs.safeLong(
                "afinador_a4", TunerLogic.A4_DEFAULT.toLong(),
            ).toInt(),
        )
        autoReconnect = prefs.safeBoolean("reconectar_automatico", true)
        lastPedalName = prefs.safeString("ultimo_pedal_nome", "")
            ?.take(80) ?: ""
        lastPedalAddress = prefs.safeString("ultimo_pedal_endereco", "")
            ?.take(32) ?: ""
        lastWriteAt = saneTimestamp(prefs.safeLong("ultima_gravacao", 0L))
        lastReadMs = prefs.safeLong("ultima_leitura_ms", 0L)
            .coerceIn(0L, 10L * 60L * 1000L)
        loadDiagnostic()
        loadLocalNames()
        restorePendingInstall(prefs)
        CrashCapture.breadcrumb("estado guardado carregado")
        ble = BleClient(
            this,
            onLog = { msg ->
                addDiagnostic(msg)
                // Durante a leitura chegam muitas linhas: a tela
                // de Ajustes redesenha no máximo a cada 400 ms,
                // em vez de reconstruir tudo a cada preset.
                if (tab == "Ajustes" && !logRenderScheduled) {
                    logRenderScheduled = true
                    window.decorView.postDelayed({
                        logRenderScheduled = false
                        if (!destroying && tab == "Ajustes") render()
                    }, 400)
                }
            },
            onState = { msg ->
                bleState = msg
                if (msg == "Sem permissão") permissionNeeded = true
                render()
            },
            onReady = { name, address ->
                CrashCapture.breadcrumb("conexão pronta")
                // Conectou: guarda como último pedal e lê sozinho,
                // sem etapa manual de testar leitura.
                reconnecting = false
                permissionNeeded = false
                saveLastPedal(name, address)
                bleState = "Lendo preset atual"
                render()
                runFullRead(auto = true)
            },
            onDisconnected = {
                CrashCapture.breadcrumb("conexão caiu")
                // Queda com o app aberto: uma tentativa limitada
                // de reconectar, se a opção estiver ligada.
                identity = ""
                if (!loadLastRead()) source = Source.DESCONECTADO
                else source = Source.MEMORIA
                if (!demo && tab == "Presets") {
                    tab = "Pedal"
                    animateNextRender = true
                }
                if (!demo) {
                    // Histórico saneado para o estado sem pedal:
                    // Presets sai, Biblioteca e Afinador ficam,
                    // porque os dois funcionam desconectado.
                    val clean = NavigationLogic.sanitizeHistory(
                        tabHistory, connected = false,
                    )
                    tabHistory.clear()
                    tabHistory.addAll(clean)
                }
                if (!destroying && autoReconnect &&
                    lastPedalAddress.isNotBlank() && !dropRetryUsed
                ) {
                    dropRetryUsed = true
                    bleState = "Conexão caiu, tentando reconectar"
                    render()
                    window.decorView.postDelayed({
                        if (!destroying && !ble.ready) {
                            startReconnect(auto = true)
                        }
                    }, 1_000)
                } else {
                    bleState = "Desconectado"
                    render()
                }
            },
        )
        if (loadLastRead()) source = Source.MEMORIA
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        CrashCapture.breadcrumb("desenho inicial")
        render()
        CrashCapture.breadcrumb("tela inicial pronta")
        window.decorView.postDelayed({
            if (!destroying) showSavedCrashIfAny()
        }, 350)
        handleShortcutIntent(intent)
        handlePresetLink(intent)
        // Checagem de atualização fora do caminho de abertura:
        // a tela desenha e a reconexão começa primeiro, a rede
        // da atualização espera alguns segundos.
        window.decorView.postDelayed({
            if (!destroying) maybeCheckUpdate()
        }, 4_000)
        // Abrir o app reconecta no último pedal e lê sozinho,
        // sem passar por Ajustes e sem botão de testar leitura.
        if (autoReconnect && lastPedalAddress.isNotBlank()) {
            if (hasBlePermissions()) {
                startReconnect(auto = true)
            } else {
                permissionNeeded = true
                bleState = "Sem permissão de Bluetooth"
                render()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        restorePendingInstall(prefs)
        val file = pendingInstallFile
        val version = pendingInstallVersion
        if (awaitingInstallPermission && file != null && version != null &&
            ApkInstaller.canInstall(this)
        ) {
            awaitingInstallPermission = false
            savePendingInstall()
            window.decorView.post {
                if (!destroying) showInstallDialog(version, file)
            }
        }
        // Voltou para a frente ainda na aba Afinador: o
        // microfone que parou no fundo volta a escutar, se a
        // permissão estiver dada. Sem permissão, nada é pedido
        // aqui: o pedido só acontece ao entrar na aba ou no
        // botão do cartão de permissão.
        if (tab == "Afinador" && hasMicPermission()) {
            if (tunerError == "sem-permissao") {
                tunerError = ""
                render()
            }
            startTunerMic()
        }
    }

    private fun hasMicPermission(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun restorePendingInstall(
        prefs: android.content.SharedPreferences,
    ) {
        val name = prefs.safeString("update_pendente_arquivo", null)
            ?.take(80)
        val version = prefs.safeString("update_pendente_versao", null)
            ?.take(24)
        val size = prefs.safeLong("update_pendente_tamanho", 0L)
            .coerceAtLeast(0L)
        awaitingInstallPermission =
            prefs.safeBoolean("update_aguardando_permissao", false)
        val file = name?.let { File(File(cacheDir, "update"), it) }
        val state = UpdateFlow.pendingState(
            pendingVersion = version,
            currentVersion = BuildConfig.VERSION_NAME,
            fileExists = file?.isFile == true,
            fileSize = file?.length() ?: 0L,
            expectedSize = size,
        )
        when (state) {
            UpdateFlow.Pending.READY -> {
                pendingInstallFile = file
                pendingInstallVersion = version
                pendingInstallSize = size
            }
            UpdateFlow.Pending.NONE -> {
                pendingInstallFile = null
                pendingInstallVersion = null
                pendingInstallSize = 0L
            }
            else -> {
                // Já instalada ou arquivo quebrado: limpa o estado
                // para o botão nunca apontar para nada.
                pendingInstallFile = null
                pendingInstallVersion = null
                pendingInstallSize = 0L
                awaitingInstallPermission = false
                prefs.edit()
                    .remove("update_pendente_arquivo")
                    .remove("update_pendente_versao")
                    .remove("update_pendente_tamanho")
                    .remove("update_aguardando_permissao")
                    .apply()
            }
        }
    }

    private fun savePendingInstall() {
        val file = pendingInstallFile
        val version = pendingInstallVersion
        if (file == null || version == null) {
            prefs.edit()
                .remove("update_pendente_arquivo")
                .remove("update_pendente_versao")
                .remove("update_pendente_tamanho")
                .remove("update_aguardando_permissao")
                .apply()
            return
        }
        prefs.edit()
            .putString("update_pendente_arquivo", file.name)
            .putString("update_pendente_versao", version)
            .putLong("update_pendente_tamanho", pendingInstallSize)
            .putBoolean(
                "update_aguardando_permissao", awaitingInstallPermission
            )
            .apply()
    }

    private fun rememberDownloaded(version: String, file: File) {
        pendingInstallFile = file
        pendingInstallVersion = version
        pendingInstallSize = file.length()
        savePendingInstall()
        if (tab == "Ajustes") render()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            handleShortcutIntent(intent)
            handlePresetLink(intent)
        }
    }

    /** Atalho por função: pedal, guitarra ou presets. */
    private fun handleShortcutIntent(intent: Intent?) {
        when (intent?.getStringExtra("atalho")) {
            "presets" -> if (tab != "Presets") goTab("Presets")
            "pedal" -> if (tab != "Pedal") goTab("Pedal")
        }
    }

    override fun onPause() {
        // Fundo ou tela desligada: o microfone do afinador
        // para na hora. Ele só volta com a aba aberta e o app
        // na frente.
        stopTunerMic()
        super.onPause()
    }

    override fun onDestroy() {
        destroying = true
        stopTunerMic()
        if (::ble.isInitialized) ble.disconnect()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Girar o tablet ou redimensionar a janela troca entre a
        // interface de celular e a de tablet sem perder o estado.
        // Trocar o idioma do sistema também cai aqui, sem
        // recriar a tela nem derrubar a conexão.
        I18n.resolve(languageChoice, systemLanguage(newConfig))
        render()
    }

    /** Janela larga de tablet, por largura e não por modelo. */
    private fun wide(): Boolean =
        resources.configuration.screenWidthDp >= 600

    private fun veryWide(): Boolean =
        resources.configuration.screenWidthDp >= 900

    private fun systemLanguage(
        config: Configuration = resources.configuration,
    ): String = try {
        config.locales[0].language
    } catch (_: Throwable) {
        "pt"
    }

    private fun saneTimestamp(value: Long): Long {
        val latest = System.currentTimeMillis() + 24L * 60L * 60L * 1000L
        return if (value in 1..latest) value else 0L
    }

    private fun bleReady(): Boolean =
        ::ble.isInitialized && ble.ready

    @Deprecated("voltar tratado aqui")
    override fun onBackPressed() {
        // Voltar navega dentro do app e só fecha no fim da
        // pilha. Na demonstração, o voltar sai dela antes de
        // tudo. O destino vem do histórico saneado: aba que
        // não existe no estado atual, como Presets sem pedal,
        // e repetição da aba atual nunca são destino. Sair da
        // aba Afinador pelo voltar para o microfone na hora,
        // no desenho da aba seguinte.
        if (demo) {
            closeDemo()
            return
        }
        val (next, rest) = NavigationLogic.back(
            tabHistory, tab, connectedLike(),
        )
        tabHistory.clear()
        tabHistory.addAll(rest)
        if (next == null) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        } else {
            if (tab == "Afinador" && next != "Afinador") {
                stopTunerMic()
            }
            tab = next
            animateNextRender = true
            render()
        }
    }

    private fun goTab(rawNext: String) {
        val connected = connectedLike()
        val next = NavigationLogic.sanitizeTab(rawNext, connected)
        if (next == tab) return
        if (tab == "Afinador" && next != "Afinador") stopTunerMic()
        val history = NavigationLogic.push(
            tabHistory, tab, next, connected,
        )
        tabHistory.clear()
        tabHistory.addAll(history)
        tab = next
        animateNextRender = true
        render()
    }

    /** Conectado de verdade ou demonstração: barra completa. */
    private fun connectedLike(): Boolean =
        demo || (source == Source.PEDAL && identity.isNotBlank())

    /**
     * Barra inteligente: desconectado Conectar, Afinador e
     * Ajustes, sem presets; conectado Pedal, Presets,
     * Biblioteca, Afinador e Ajustes.
     */
    private fun navItems(): List<String> =
        NavigationLogic.navItems(connectedLike())

    private fun navTap(name: String) {
        if (name == "Conectar") {
            // Navegar primeiro e desenhar na hora, nas duas
            // interfaces, celular e trilho do tablet. Antes a
            // aba mudava por dentro sem redesenho e, com a
            // reconexão já em andamento, o fluxo voltava cedo
            // sem desenhar nada: Ajustes virava beco e o voltar
            // caía no mesmo lugar.
            if (tab != "Pedal") goTab("Pedal")
            if (!reconnecting) connectFlow()
        } else {
            goTab(name)
        }
    }

    /** Demonstração só por botão explícito em Ajustes. */
    private fun openDemo() {
        if (!demo) {
            preDemoSource = source
            preDemoName = presetName
            preDemoSlot = slotIndex
            preDemoBytes = presetBytes.copyOf()
            preDemoOriginal = originalBytes?.copyOf()
            preDemoBank = bankPresets
            preDemoBankWarning = bankWarning
        }
        val out = RustCore.command(JSONObject().put("cmd", "demo_preset"))
        if (out.optBoolean("ok")) {
            presetBytes = jsonBytes(out.getJSONObject("preset").getJSONArray("bytes"))
        }
        presetName = "Limpo de demonstração"
        originalBytes = presetBytes.copyOf()
        slotIndex = 6
        bankPresets = null
        bankWarning = null
        source = Source.DEMO
        goTab("Pedal")
    }

    /**
     * Sai da demonstração e volta ao estado real anterior:
     * pedal conectado, último preset lido, biblioteca ou
     * desconectado, sem perder nada do que estava na tela.
     */
    private fun closeDemo() {
        if (!demo) return
        val before = preDemoSource
        presetName = preDemoName
        slotIndex = preDemoSlot
        preDemoBytes?.let { presetBytes = it.copyOf() }
        originalBytes = preDemoOriginal?.copyOf()
        bankPresets = preDemoBank
        bankWarning = preDemoBankWarning
        source = when {
            before == Source.PEDAL && bleReady() -> Source.PEDAL
            before == Source.PEDAL ->
                if (loadLastRead()) Source.MEMORIA else Source.DESCONECTADO
            before != null -> before
            loadLastRead() -> Source.MEMORIA
            else -> Source.DESCONECTADO
        }
        preDemoSource = null
        tabHistory.clear()
        if (tab == "Afinador") stopTunerMic()
        tab = "Pedal"
        render()
    }

    /**
     * Último preset lido do pedal, salvo localmente na leitura com
     * sucesso. Sem leitura anterior, devolve falso e nada é
     * inventado para a tela inicial.
     */
    private fun loadLastRead(): Boolean {
        val raw = prefs.safeString("ultimo_preset_lido", null) ?: return false
        return try {
            val item = JSONObject(raw)
            presetBytes = jsonBytes(item.getJSONArray("bytes"))
            originalBytes = presetBytes.copyOf()
            presetName = item.optString("nome", "Preset do pedal").take(80)
            slotIndex = item.optInt("slot", 6).coerceIn(0, 35)
            lastReadAt = saneTimestamp(item.optLong("quando", 0L))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun saveLastRead() {
        lastReadAt = System.currentTimeMillis()
        val item = JSONObject()
            .put("nome", presetName)
            .put("slot", slotIndex)
            .put("bytes", bytesJson(presetBytes))
            .put("quando", lastReadAt)
        prefs.edit()
            .putString("ultimo_preset_lido", item.toString()).apply()
    }

    private fun lastReadWhen(): String {
        if (lastReadAt <= 0L) return ""
        val fmt = SimpleDateFormat(I18n.dateTimePattern(), I18n.locale())
        return fmt.format(Date(lastReadAt))
    }

    private fun saveLastPedal(name: String, address: String) {
        if (address.isBlank()) return
        // O nome lido do pedal, com firmware, é o mais útil no
        // selo de reconexão. Sem ele, fica o nome do Bluetooth.
        val display = when {
            identity.isNotBlank() -> identity
            name.isNotBlank() -> name
            else -> "Tank-G v2"
        }
        lastPedalName = display
        lastPedalAddress = address
        prefs.edit()
            .putString("ultimo_pedal_nome", display)
            .putString("ultimo_pedal_endereco", address)
            .apply()
    }

    private fun lastPedalLabel(): String =
        lastPedalName.ifBlank { "Tank-G v2" }

    private fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= 31) {
            checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * Reconecta no último pedal por tempo limitado e, ao
     * conectar, a leitura completa roda sozinha pelo onReady.
     * Sem último pedal, procura um novo, que também lê sozinho
     * ao conectar. Nunca passa pela tela de Ajustes.
     */
    private fun startReconnect(auto: Boolean) {
        if (ble.ready) {
            runFullRead(auto = auto)
            return
        }
        if (reconnecting) return
        if (!hasBlePermissions()) {
            permissionNeeded = true
            bleState = "Sem permissão de Bluetooth"
            render()
            if (!auto) {
                ensureBlePermissions { startReconnect(auto = false) }
            }
            return
        }
        permissionNeeded = false
        CrashCapture.breadcrumb("conexão início")
        reconnecting = true
        if (!auto) dropRetryUsed = false
        val target = lastPedalAddress.ifBlank { null }
        bleState = if (target != null) {
            "Reconectando no ${lastPedalLabel()}"
        } else {
            "Procurando o pedal"
        }
        render()
        ble.scanAndConnect(
            targetAddress = target,
            targetName = if (target != null) lastPedalLabel() else null,
            timeoutMs = 15_000,
        ) { success ->
            reconnecting = false
            if (!success && !ble.ready) {
                // Estado honesto e botão de novo na tela Pedal,
                // sem varredura infinita.
                if (bleState != "Bluetooth desligado" &&
                    bleState != "Sem permissão"
                ) {
                    bleState = if (target != null) {
                        "Não achei ${lastPedalLabel()}"
                    } else {
                        "Pedal não encontrado"
                    }
                }
                render()
            }
        }
    }

    private fun jsonBytes(arr: JSONArray): IntArray =
        // Nunca aloca pelo tamanho vindo de estado guardado ou
        // arquivo: preset válido tem 21 bytes, o resto é lixo.
        PresetGuard.normalize(
            IntArray(21) { i ->
                if (i < arr.length()) arr.optInt(i, 0) else 0
            },
        )

    private fun bytesJson(bytes: IntArray): JSONArray {
        val arr = JSONArray()
        bytes.forEach { arr.put(it) }
        return arr
    }

    private fun slotLabel(i: Int): String = "%d%s".format(i / 4 + 1, 'A' + (i % 4))

    private fun dirty(): Boolean {
        val original = originalBytes ?: return false
        return !presetBytes.contentEquals(original)
    }

    private fun bytesToByteArray(bytes: IntArray): ByteArray =
        ByteArray(bytes.size) { bytes[it].toByte() }

    private fun byteArrayToInts(bytes: ByteArray): IntArray =
        PresetGuard.normalize(bytes)

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun text(
        s: String,
        size: Float,
        color: Int = paper,
        bold: Boolean = false,
        spacing: Float = 0f,
    ): TextView = TextView(this).apply {
        text = I18n.tr(s)
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        if (spacing != 0f) letterSpacing = spacing
        includeFontPadding = false
    }

    private fun rounded(bg: Int, radius: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radius).toFloat()
            setColor(bg)
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private inner class StageBackground : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return
            try {
                if (oled || !focada) {
                    // Palco limpo é fundo plano e arejado, sem
                    // brilho. OLED é preto puro nas duas.
                    paint.shader = null
                    paint.color = pal.bg
                    canvas.drawRect(b, paint)
                    return
                }
                // Focada escura e clara: brilho radial contido
                // no topo, como na prévia F.
                paint.shader = RadialGradient(
                    b.width() / 2f,
                    0f,
                    maxOf(1f, maxOf(b.width(), b.height()) * 1.1f),
                    intArrayOf(pal.bgTop, pal.bg, pal.bg),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(b, paint)
                paint.shader = null
            } catch (_: Throwable) {
                try {
                    paint.shader = null
                    paint.color = pal.bg
                    canvas.drawRect(b, paint)
                } catch (_: Throwable) {
                }
            }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("obrigatório na API")
        override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
    }

    private inner class KnobView(
        var fraction: Float,
        private val sizeDp: Int = 52,
        private val detents: Int = 0,
    ) : View(this) {
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(7).toFloat()
            strokeCap = Paint.Cap.ROUND
        }
        private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1).toFloat()
        }
        private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = dp(3).toFloat()
            strokeCap = Paint.Cap.ROUND
        }

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(dp(sizeDp), dp(sizeDp))
        }

        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            val r = c - dp(if (detents > 1) 11 else 6)
            val rect = RectF(c - r, c - r, c + r, c + r)
            arc.color = pal.line
            canvas.drawArc(rect, 135f, 270f, false, arc)
            arc.color = red
            canvas.drawArc(rect, 135f, 270f * fraction.coerceIn(0f, 1f), false, arc)
            // Detentes visíveis nos seletores discretos, amp e
            // cab: cada posição tem a sua marca no arco.
            if (detents > 1) {
                mark.color = pal.faint
                for (i in 0 until detents) {
                    val a = Math.toRadians(
                        (135f + 270f * i / (detents - 1)).toDouble(),
                    )
                    canvas.drawLine(
                        c + (Math.cos(a) * (r + dp(3))).toFloat(),
                        c + (Math.sin(a) * (r + dp(3))).toFloat(),
                        c + (Math.cos(a) * (r + dp(6))).toFloat(),
                        c + (Math.sin(a) * (r + dp(6))).toFloat(),
                        mark,
                    )
                }
            }
            body.color = pal.card2
            canvas.drawCircle(c, c, r - dp(7), body)
            ring.color = pal.line
            canvas.drawCircle(c, c, r - dp(7), ring)
            mark.color = paper
            val angle = Math.toRadians((135f + 270f * fraction.coerceIn(0f, 1f)).toDouble())
            val inner = r - dp(16)
            val outer = r - dp(9)
            canvas.drawLine(
                c + (Math.cos(angle) * inner).toFloat(),
                c + (Math.sin(angle) * inner).toFloat(),
                c + (Math.cos(angle) * outer).toFloat(),
                c + (Math.sin(angle) * outer).toFloat(),
                mark,
            )
        }
    }

    private fun render() {
        if (destroying) return
        if (draggingControl) {
            // Redesenhar no meio do arrasto troca a vista debaixo
            // do dedo, inclusive com o estado da leitura chegando
            // a cada seis presets. O desenho espera soltar.
            renderPending = true
            return
        }
        // Invariante dos seis blocos: sempre 21 bytes válidos.
        presetBytes = PresetGuard.normalize(presetBytes)
        originalBytes = originalBytes?.let { PresetGuard.normalize(it) }
        slotIndex = slotIndex.coerceIn(0, 35)
        try {
            renderInternal()
            renderFailed = false
        } catch (e: Throwable) {
            // Motivo gravado de verdade, de forma síncrona, antes
            // da tela de segurança: etapa, aba, idioma, interface
            // e pilha completa. Era aqui que o diagnóstico vinha
            // vazio, com a linha curta agendada para um segundo
            // depois e a cópia sem a falha guardada.
            val stage = CrashCapture.lastStage()
            try {
                val report = DiagnosticGuard.formatRenderFailure(
                    versionName = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE,
                    atMillis = System.currentTimeMillis(),
                    stage = stage,
                    tab = tab,
                    language = languageChoice,
                    interfaceMode = interfaceMode,
                    error = e,
                )
                CrashCapture.saveRenderFailure(report, stage)
            } catch (_: Throwable) {
            }
            try {
                addDiagnostic("Erro ao desenhar a tela: ${e.message}")
                saveDiagnosticNow()
            } catch (_: Throwable) {
            }
            if (!renderFailed) {
                renderFailed = true
                try {
                    setContentView(safetyScreen())
                } catch (_: Throwable) {
                }
            }
        }
    }

    /** Tela de segurança com saída: tentar de novo redesenha. */
    private fun safetyScreen(): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = rounded(pal.bg, 0)
            setPadding(dp(28), dp(48), dp(28), dp(28))
        }
        column.addView(
            text(
                "Algo falhou ao desenhar a tela. O motivo ficou " +
                    "guardado no diagnóstico. Toque em tentar de " +
                    "novo ou feche e abra o Tonka.",
                16f,
                paper,
            ).apply { gravity = Gravity.CENTER },
        )
        column.addView(
            bigButton("Tentar de novo", primary = true) {
                renderFailed = false
                render()
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(20), 0, 0) },
        )
        return column
    }

    /** Redesenho depois do gesto, nunca no meio do toque. */
    private fun postRender() {
        if (renderPosted) return
        renderPosted = true
        window.decorView.post {
            renderPosted = false
            if (!destroying) render()
        }
    }

    private fun safeToast(msg: String, long: Boolean = true) {
        try {
            Toast.makeText(
                this,
                I18n.tr(msg),
                if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT,
            ).show()
        } catch (_: Throwable) {
            try {
                addDiagnostic(msg)
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Diálogo assíncrono nunca cai com a tela saindo, e todo
     * diálogo ganha X visível para fechar, com rótulo Fechar nos
     * três idiomas e alvo de 48dp, sem depender só de voltar ou
     * tocar fora.
     */
    private fun AlertDialog.Builder.showSafely(): AlertDialog? {
        if (destroying || isFinishing || isDestroyed) return null
        return try {
            val dialog = show()
            try {
                // Diálogo na paleta do tema escolhido, não no tema
                // do sistema: texto nunca some no fundo errado.
                dialog.window?.setBackgroundDrawable(
                    rounded(pal.card, 24, pal.line),
                )
                fun paint(view: View) {
                    when (view) {
                        is EditText -> {
                            view.setTextColor(paper)
                            view.setHintTextColor(muted)
                        }
                        is Button -> view.setTextColor(redSoft)
                        is TextView -> view.setTextColor(paper)
                    }
                    if (view is ViewGroup) {
                        for (i in 0 until view.childCount) {
                            paint(view.getChildAt(i))
                        }
                    }
                }
                dialog.window?.decorView?.let { paint(it) }
            } catch (_: Throwable) {
            }
            try {
                val decor = dialog.window?.decorView as? FrameLayout
                if (decor != null) {
                    val close = text("✕", 17f, paper, bold = true).apply {
                        gravity = Gravity.CENTER
                        contentDescription = I18n.tr("Fechar")
                        background = rounded(altBg, 999, cardLine)
                        minWidth = dp(48)
                        minHeight = dp(48)
                        setPadding(dp(12), dp(12), dp(12), dp(12))
                        setOnClickListener { dialog.dismiss() }
                    }
                    decor.addView(
                        close,
                        FrameLayout.LayoutParams(
                            dp(48),
                            dp(48),
                            Gravity.TOP or Gravity.END,
                        ).apply { setMargins(0, dp(6), dp(6), 0) },
                    )
                }
            } catch (_: Throwable) {
                // X é reforço: o diálogo continua fechando pelos
                // botões e pelo voltar mesmo se o enfeite falhar.
            }
            dialog
        } catch (e: Throwable) {
            try {
                addDiagnostic("Erro ao mostrar diálogo: ${e.message}")
            } catch (_: Throwable) {
            }
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun renderInternal() {
        // Callback atrasado depois de fechar o app não redesenha
        // janela morta nem vira crash.
        if (destroying) return
        // Barras do sistema transparentes sobre o fundo do tema,
        // sem faixa preta: ícones escuros no claro, claros no
        // escuro, e preto puro só no OLED.
        window.statusBarColor = if (oled) Color.BLACK else Color.TRANSPARENT
        window.navigationBarColor =
            if (oled) Color.BLACK else Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 30) {
            val controller = window.insetsController
            val lightBars =
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            controller?.setSystemBarsAppearance(
                if (lightTheme) lightBars else 0,
                lightBars,
            )
        } else {
            @Suppress("DEPRECATION")
            var flags = window.decorView.systemUiVisibility
            flags = if (lightTheme) {
                flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                    View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            } else {
                flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() and
                    View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            }
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = flags
        }
        val frame = FrameLayout(this).apply { background = StageBackground() }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(
                column,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        if (wide()) {
            // Tablet: trilho lateral libera a altura toda para a
            // cadeia e para a grade, em retrato e em paisagem.
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            row.addView(
                sideRail(),
                LinearLayout.LayoutParams(
                    dp(112),
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            row.addView(
                scroll,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    1f,
                ),
            )
            frame.addView(
                row,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        } else {
            frame.addView(
                scroll,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            val nav = bottomNav()
            floatingNav = nav
            frame.addView(nav)
        }
        frame.setOnApplyWindowInsetsListener { v, insets ->
            val top: Int
            val bottom: Int
            val left: Int
            val right: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                top = bars.top
                bottom = bars.bottom
                left = bars.left
                right = bars.right
            } else {
                @Suppress("DEPRECATION")
                top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottom = insets.systemWindowInsetBottom
                @Suppress("DEPRECATION")
                left = insets.systemWindowInsetLeft
                @Suppress("DEPRECATION")
                right = insets.systemWindowInsetRight
            }
            if (wide()) {
                column.setPadding(
                    dp(if (focada) 36 else 28),
                    top + dp(20),
                    right + dp(if (focada) 36 else 28),
                    bottom + dp(28),
                )
            } else {
                // Respiro para o fim da rolagem passar da barra
                // flutuante: altura dela, margem de baixo e folga.
                // Palco limpo respira mais nas laterais, 22dp, e a
                // Focada usa 30dp, como nas prévias.
                val side = if (focada) 30 else 22
                column.setPadding(
                    dp(side),
                    top + dp(14),
                    dp(side),
                    bottom + dp(150),
                )
                floatingNav?.let { nav ->
                    val lp = nav.layoutParams as FrameLayout.LayoutParams
                    lp.bottomMargin = bottom + dp(14)
                    nav.layoutParams = lp
                }
            }
            railPadding?.invoke(top, bottom, left)
            v.invalidate()
            insets
        }
        // Entrar e sair da aba Afinador é detectado aqui, em
        // todo caminho: barra, trilho, voltar, atalho,
        // demonstração e queda de conexão. Sair para o
        // microfone na hora. Entrar pede a permissão e liga o
        // microfone só depois do desenho, sem redesenhar no
        // meio do desenho atual.
        val previousTab = lastRenderedTab
        if (previousTab == "Afinador" && tab != "Afinador") {
            leaveTunerTab()
        }
        column.addView(topBar())
        when (tab) {
            "Pedal" -> pedalTab(column)
            "Presets" -> presetsTab(column)
            "Biblioteca" -> libraryTab(column)
            "Afinador" -> tunerTab(column)
            else -> settingsTab(column)
        }
        lastRenderedTab = tab
        root = frame
        setContentView(frame)
        if (animateNextRender) {
            // Transição suave ao trocar de aba, idioma, interface
            // ou aparência, sem atrasar a navegação.
            animateNextRender = false
            column.alpha = 0f
            column.translationY = dp(14).toFloat()
            column.animate().alpha(1f).translationY(0f)
                .setDuration(320).start()
        }
        if (previousTab != "Afinador" && tab == "Afinador") {
            window.decorView.post {
                if (!destroying && tab == "Afinador") enterTunerTab()
            }
        }
    }

    private var railPadding: ((Int, Int, Int) -> Unit)? = null
    private var floatingNav: View? = null

    private fun sideRail(): View {
        // Trilho rolável: com cinco itens conectado e janela
        // baixa em paisagem ou dividida, nada fica cortado.
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), dp(24), dp(12), dp(24))
        }
        railPadding = { top, bottom, left ->
            rail.setPadding(left + dp(12), top + dp(24), dp(12), bottom + dp(24))
        }
        if (!focada) {
            rail.addView(LogoView(42))
            rail.addView(View(this), LinearLayout.LayoutParams(1, dp(10)))
        }
        rail.addView(text("Tonka", 19f, paper, bold = true))
        rail.addView(View(this), LinearLayout.LayoutParams(1, dp(28)))
        val items = navItems()
        for (name in items) {
            val active = tab == name || (name == "Conectar" && tab == "Pedal")
            val fg = if (active) Color.WHITE else navInactive
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = if (active) {
                    rounded(red, if (focada) 18 else 999)
                } else {
                    null
                }
                setPadding(dp(6), dp(10), dp(6), dp(10))
                minimumHeight = dp(48)
                contentDescription = I18n.tr(name)
                isSelected = active
                setOnClickListener { navTap(name) }
                if (name !in prevNavIds && prevNavIds.isNotEmpty()) {
                    alpha = 0f
                    translationY = dp(12).toFloat()
                    scaleX = 0.82f
                    scaleY = 0.82f
                    animate().alpha(1f).translationY(0f)
                        .scaleX(1f).scaleY(1f)
                        .setDuration(500).start()
                }
            }
            item.addView(
                NavIconView(name, fg),
                LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                },
            )
            item.addView(
                text(name, 12f, fg, bold = active).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(3), 0, 0)
                    // Rótulo quebra em vez de cortar, nos três
                    // idiomas e com fonte grande do sistema.
                    maxLines = 2
                },
            )
            rail.addView(
                item,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(5), 0, dp(5)) },
            )
        }
        prevNavIds = items.toSet()
        rail.addView(View(this), LinearLayout.LayoutParams(1, dp(16), 1f))
        rail.addView(
            text(
                pillText(),
                11f,
                if (connectedLike()) redSoft else muted,
                bold = true,
            ).apply { gravity = Gravity.CENTER },
        )
        return ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            background = rounded(pal.bar, 0, pal.line)
            addView(
                rail,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
    }

    /** Logo do Palco limpo: círculo vermelho com botão giratório. */
    private inner class LogoView(private val sizeDp: Int) : View(this) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(dp(sizeDp), dp(sizeDp))
        }

        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            fill.color = red
            canvas.drawCircle(c, c, c, fill)
            stroke.color = Color.WHITE
            stroke.strokeWidth = dp(3).toFloat()
            canvas.drawCircle(c, c, c * 0.55f, stroke)
            canvas.drawLine(
                c,
                c,
                c + c * 0.38f,
                c - c * 0.38f,
                stroke,
            )
            fill.color = Color.WHITE
            canvas.drawCircle(c, c, dp(3).toFloat(), fill)
        }
    }

    private fun pillText(): String = when {
        demo -> "Demonstração"
        reconnecting -> "Reconectando no ${lastPedalLabel()}"
        permissionNeeded && !ble.ready -> "Sem permissão de Bluetooth"
        source == Source.PEDAL && identity.isNotBlank() -> "$identity conectado"
        bleState.startsWith("Lendo") -> bleState
        bleState.startsWith("Gravando") -> bleState
        bleState.startsWith("Trocando") -> bleState
        bleState.startsWith("Procurando") -> bleState
        bleState.startsWith("Conectando") -> bleState
        bleState.startsWith("Reconectando") -> bleState
        source == Source.DESCONECTADO || source == Source.MEMORIA -> "Desconectado"
        else -> bleState
    }

    private fun topBar(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(14))
        }
        if (focada) {
            // Focada: só ponto de estado e nome, sem enfeite.
            val dot = View(this).apply {
                background = rounded(
                    if (connectedLike()) red else pal.faint,
                    999,
                )
            }
            row.addView(
                dot,
                LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                    setMargins(0, 0, dp(9), 0)
                },
            )
            row.addView(text("Tonka", 21f, paper, bold = true))
            row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        } else {
            // Palco limpo: logo circular, nome grande, subtítulo
            // e pílula de estado à direita.
            row.addView(LogoView(42))
            val titles = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            titles.addView(text("Tonka", 30f, paper, bold = true))
            titles.addView(
                text("Editor do Tank-G v2", 12.5f, muted).apply {
                    setPadding(0, dp(3), 0, 0)
                },
            )
            row.addView(titles)
            row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            val connected = connectedLike()
            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(
                    pal.card,
                    999,
                    if (connected) red else pal.line,
                )
                setPadding(dp(12), dp(7), dp(12), dp(7))
            }
            pill.addView(
                View(this).apply {
                    background = rounded(
                        when {
                            connected -> red
                            reconnecting -> Color.parseColor("#F5A623")
                            else -> pal.faint
                        },
                        999,
                    )
                },
                LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                    setMargins(0, 0, dp(7), 0)
                },
            )
            pill.addView(
                text(
                    pillText(),
                    12f,
                    if (connected) paper else muted,
                    bold = true,
                ),
            )
            row.addView(pill)
        }
        if (demo) {
            // Saída da demonstração sempre visível no topo, no
            // celular e no tablet, nas duas interfaces.
            val exit = text("Sair da demonstração", 12f, Color.WHITE, bold = true)
                .apply {
                    background = rounded(red, 999)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    minimumHeight = dp(48)
                    gravity = Gravity.CENTER
                    contentDescription = I18n.tr("Sair da demonstração")
                    setOnClickListener { closeDemo() }
                }
            row.addView(
                exit,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(dp(8), 0, 0, 0) },
            )
        }
        return row
    }

    /** Ícone desenhado de cada aba, traço simples na cor pedida. */
    private inner class NavIconView(
        private val name: String,
        private val color: Int,
    ) : View(this) {
        // A cor vem do construtor, nomeada sem sombra do Paint:
        // antes o traço lia a cor do próprio pincel, preto, e os
        // ícones inativos sumiam sobre o preto puro do OLED.
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = this@NavIconView.color
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = this@NavIconView.color
        }

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(dp(24), dp(24))
        }

        override fun onDraw(canvas: Canvas) {
            val u = width / 24f
            fun r(x: Float, y: Float, x2: Float, y2: Float, rad: Float) =
                canvas.drawRoundRect(
                    RectF(x * u, y * u, x2 * u, y2 * u),
                    rad * u,
                    rad * u,
                    stroke,
                )
            fun line(x: Float, y: Float, x2: Float, y2: Float) =
                canvas.drawLine(x * u, y * u, x2 * u, y2 * u, stroke)
            fun dot(x: Float, y: Float, rad: Float) =
                canvas.drawCircle(x * u, y * u, rad * u, fill)
            when (name) {
                "Conectar" -> {
                    // Bluetooth simples.
                    line(7f, 8f, 17f, 16f)
                    line(17f, 8f, 7f, 16f)
                    line(12f, 4f, 17f, 8f)
                    line(12f, 20f, 17f, 16f)
                    line(12f, 4f, 12f, 20f)
                }
                "Pedal" -> {
                    // Caixinha do pedal com dois botões e o footswitch.
                    r(5f, 3f, 19f, 21f, 3f)
                    dot(9f, 7.5f, 1.4f)
                    dot(15f, 7.5f, 1.4f)
                    canvas.drawCircle(12f * u, 15.5f * u, 2.6f * u, stroke)
                }
                "Presets" -> {
                    // Grade de quatro blocos.
                    r(4f, 4f, 11f, 11f, 2f)
                    r(13f, 4f, 20f, 11f, 2f)
                    r(4f, 13f, 11f, 20f, 2f)
                    r(13f, 13f, 20f, 20f, 2f)
                }
                "Biblioteca" -> {
                    // Livro com lombada.
                    r(5f, 3f, 19f, 21f, 2f)
                    line(9f, 3f, 9f, 21f)
                }
                "Afinador" -> {
                    // Diapasão: dois garfos, curva e haste.
                    line(8f, 3f, 8f, 10f)
                    line(16f, 3f, 16f, 10f)
                    canvas.drawArc(
                        RectF(8f * u, 6f * u, 16f * u, 15f * u),
                        0f, 180f, false, stroke,
                    )
                    line(12f, 14.5f, 12f, 20f)
                    line(8.5f, 20f, 15.5f, 20f)
                }
                else -> {
                    // Ajustes: engrenagem simples das prévias.
                    canvas.drawCircle(12f * u, 12f * u, 3.2f * u, stroke)
                    line(12f, 3f, 12f, 6f)
                    line(12f, 18f, 12f, 21f)
                    line(3f, 12f, 6f, 12f)
                    line(18f, 12f, 21f, 12f)
                    line(5.6f, 5.6f, 7.7f, 7.7f)
                    line(16.3f, 16.3f, 18.4f, 18.4f)
                    line(18.4f, 5.6f, 16.3f, 7.7f)
                    line(7.7f, 16.3f, 5.6f, 18.4f)
                }
            }
        }
    }

    /** Verde de afinado legível no claro, escuro e OLED. */
    private fun tunerGreen(): Int =
        if (lightTheme) c("#16834B") else c("#42D17C")

    /**
     * Medidor do afinador. Palco limpo usa semicírculo com
     * agulha, Focada usa trilha horizontal com marcador, como
     * na prévia aprovada. Zona verde no centro, dentro de
     * 5 cents é afinado. A agulha desliza até o valor novo em
     * vez de pular a cada janela de amostras.
     */
    private inner class TunerMeterView : View(this) {
        var cents: Double = 0.0
            set(value) {
                field = value.coerceIn(-50.0, 50.0)
                animateNeedle()
            }
        var heard: Boolean = false
            set(value) {
                field = value
                if (!value) {
                    displayedCents = 0.0
                    needleAnimating = false
                }
                invalidate()
            }
        private var displayedCents = 0.0
        private var needleAnimating = false
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private fun animateNeedle() {
            if (needleAnimating || !heard) {
                invalidate()
                return
            }
            needleAnimating = true
            postOnAnimation(object : Runnable {
                override fun run() {
                    if (!heard) {
                        needleAnimating = false
                        return
                    }
                    displayedCents += (cents - displayedCents) * 0.35
                    if (kotlin.math.abs(cents - displayedCents) < 0.1) {
                        displayedCents = cents
                    }
                    invalidate()
                    if (displayedCents != cents) {
                        postOnAnimation(this)
                    } else {
                        needleAnimating = false
                    }
                }
            })
        }

        override fun onMeasure(w: Int, h: Int) {
            val width = MeasureSpec.getSize(w)
            setMeasuredDimension(
                width,
                dp(if (focada) 56 else 104),
            )
        }

        override fun onDraw(canvas: Canvas) {
            val green = tunerGreen()
            val shown = displayedCents
            if (focada) {
                val cy = height / 2f
                val left = dp(10).toFloat()
                val right = width - dp(10).toFloat()
                val span = right - left
                paint.style = Paint.Style.FILL
                paint.color = pal.card2
                canvas.drawRoundRect(
                    RectF(left, cy - dp(4), right, cy + dp(4)),
                    dp(4).toFloat(), dp(4).toFloat(), paint,
                )
                val zoneHalf = span * 0.05f
                paint.color = green
                canvas.drawRoundRect(
                    RectF(
                        width / 2f - zoneHalf, cy - dp(4),
                        width / 2f + zoneHalf, cy + dp(4),
                    ),
                    dp(4).toFloat(), dp(4).toFloat(), paint,
                )
                paint.color = muted
                canvas.drawRect(
                    width / 2f - dp(1), cy - dp(11),
                    width / 2f + dp(1), cy + dp(11), paint,
                )
                if (heard) {
                    val x = width / 2f +
                        (shown / 50.0).toFloat() * (span / 2f)
                    paint.color =
                        if (kotlin.math.abs(cents) <= 5.0) green else red
                    canvas.drawCircle(x, cy, dp(12).toFloat(), paint)
                    paint.color = Color.WHITE
                    canvas.drawCircle(x, cy, dp(5).toFloat(), paint)
                }
            } else {
                val cx = width / 2f
                val cy = height - dp(10).toFloat()
                val radius = minOf(width / 2f - dp(16), dp(92).toFloat())
                val arc = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = dp(11).toFloat()
                paint.color = pal.card2
                canvas.drawArc(arc, 180f, 180f, false, paint)
                paint.color = green
                canvas.drawArc(arc, 261f, 18f, false, paint)
                if (heard) {
                    val angle = Math.toRadians(270.0 + shown / 50.0 * 90.0)
                    val inner = radius - dp(20)
                    paint.color =
                        if (kotlin.math.abs(cents) <= 5.0) green else red
                    paint.strokeWidth = dp(4).toFloat()
                    canvas.drawLine(
                        cx, cy,
                        cx + (kotlin.math.cos(angle) * inner).toFloat(),
                        cy + (kotlin.math.sin(angle) * inner).toFloat(),
                        paint,
                    )
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(cx, cy, dp(8).toFloat(), paint)
                }
            }
        }
    }

    /** Microfone desenhado do cartão do afinador. */
    private inner class MicIconView : View(this) {
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            strokeCap = Paint.Cap.ROUND
            color = redSoft
        }

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(dp(30), dp(30))
        }

        override fun onDraw(canvas: Canvas) {
            val u = width / 30f
            canvas.drawRoundRect(
                RectF(11f * u, 3f * u, 19f * u, 17f * u),
                4f * u, 4f * u, stroke,
            )
            canvas.drawArc(
                RectF(7f * u, 8f * u, 23f * u, 23f * u),
                0f, 180f, false, stroke,
            )
            canvas.drawLine(15f * u, 23f * u, 15f * u, 27f * u, stroke)
            canvas.drawLine(10f * u, 27f * u, 20f * u, 27f * u, stroke)
        }
    }

    private fun tunerTuning(): TunerLogic.Tuning =
        TunerLogic.tuning(tunerMode)

    private fun clearTunerReading() {
        tunerHeard = false
        tunerInTune = false
        tunerAutoString = -1
        tunerNote = ""
        tunerTargetLabel = ""
        tunerFreq = 0.0
        tunerCents = 0.0
    }

    private fun saveTunerPrefs() {
        prefs.edit()
            .putString("afinador_modo", tunerMode)
            .putLong("afinador_a4", tunerA4.toLong())
            .apply()
    }

    /**
     * Aba Afinador idêntica à prévia aprovada, nas duas
     * interfaces: título, explicação, cartão do microfone
     * interno, cartão de permissão quando falta, nota grande,
     * frequência, cents, medidor, cordas alvo, afinações,
     * referência A4 e privacidade. Palco limpo tem cartão em
     * volta do medidor e semicírculo. Focada não tem cartão e
     * usa a trilha horizontal. Tablet usa o trilho lateral e
     * a mesma coluna, sem conteúdo cortado.
     */
    private fun tunerTab(column: LinearLayout) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(
            content,
            LinearLayout.LayoutParams(
                if (veryWide()) dp(860) else
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { gravity = Gravity.CENTER_HORIZONTAL },
        )
        content.addView(
            text("Afinador", 34f, paper, bold = true).apply {
                setPadding(0, dp(22), 0, dp(4))
            },
        )
        content.addView(
            text(
                "Toque uma corda perto do celular. Toque nela " +
                    "para fixar o alvo, toque de novo para voltar " +
                    "ao automático.",
                14.5f, muted,
            ).apply {
                setLineSpacing(0f, 1.35f)
                setPadding(0, 0, 0, dp(18))
            },
        )

        val micCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(pal.card, 18, pal.line)
            setPadding(dp(15), dp(13), dp(15), dp(13))
        }
        micCard.addView(MicIconView())
        val micTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        micTexts.addView(
            text("Microfone do celular", 15f, paper, bold = true),
        )
        micTexts.addView(
            text(
                "Sempre o microfone interno. Nunca Bluetooth, " +
                    "fone ou USB.",
                12.5f, muted,
            ).apply {
                setLineSpacing(0f, 1.3f)
                setPadding(0, dp(3), 0, 0)
            },
        )
        micCard.addView(
            micTexts,
            LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            ),
        )
        content.addView(micCard)

        val permissionCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 20, red)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            visibility = if (tunerError == "sem-permissao") {
                View.VISIBLE
            } else {
                View.GONE
            }
        }
        permissionCard.addView(
            text(
                "Permissão do microfone", 16f, paper, bold = true,
            ),
        )
        permissionCard.addView(
            text(
                "O Tonka usa somente o microfone interno do " +
                    "celular para ouvir a corda. A permissão pode " +
                    "ser revogada nos ajustes do celular.",
                13.5f, muted,
            ).apply {
                setLineSpacing(0f, 1.35f)
                setPadding(0, dp(6), 0, dp(10))
            },
        )
        permissionCard.addView(
            bigButton("Permitir microfone", primary = true) {
                requestMicPermission()
            },
        )
        content.addView(
            permissionCard,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(16), 0, 0) },
        )

        val tuneCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            if (!focada) {
                background = rounded(pal.card, 26, pal.line)
                setPadding(dp(22), dp(20), dp(22), dp(22))
            } else {
                setPadding(0, dp(8), 0, 0)
            }
        }
        val state = text("", 13.5f, muted).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.3f)
        }
        tuneCard.addView(state)
        val note = text(
            "· ·", if (wide()) 96f else 84f, paper,
            bold = true, spacing = -0.03f,
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        }
        tuneCard.addView(note)
        val freq = text("", 15f, muted).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(22)
        }
        tuneCard.addView(freq)
        val cents = text("", 22f, redSoft, bold = true).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(30)
            setPadding(0, dp(2), 0, 0)
        }
        tuneCard.addView(cents)
        val meter = TunerMeterView()
        tuneCard.addView(
            meter,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val scale = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        for ((index, label) in listOf("-50", "0", "+50").withIndex()) {
            scale.addView(
                text(label, 12f, muted).apply {
                    gravity = when (index) {
                        0 -> Gravity.START
                        1 -> Gravity.CENTER
                        else -> Gravity.END
                    }
                },
                LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                ),
            )
        }
        tuneCard.addView(scale)

        val stringsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16), 0, 0)
        }
        val stringViews = mutableListOf<View>()
        val stringNames = mutableListOf<TextView>()
        val stringLabels = mutableListOf<TextView>()
        for (index in 0..5) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumHeight = dp(58)
                background = rounded(
                    if (focada) pal.card else pal.card2, 17, pal.line,
                )
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener {
                    tunerSelectedString = TunerLogic.toggleString(
                        tunerSelectedString, index,
                    )
                    clearTunerReading()
                    updateTunerViews()
                }
            }
            val nameView = text("", 17f, paper, bold = true).apply {
                gravity = Gravity.CENTER
            }
            val labelView = text("", 11f, muted).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, 0)
            }
            cell.addView(nameView)
            cell.addView(labelView)
            stringViews.add(cell)
            stringNames.add(nameView)
            stringLabels.add(labelView)
            stringsRow.addView(
                cell,
                LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                ).apply {
                    setMargins(
                        if (index == 0) 0 else dp(4), 0,
                        if (index == 5) 0 else dp(4), 0,
                    )
                },
            )
        }
        tuneCard.addView(stringsRow)
        val retryButton = bigButton("Tentar de novo", primary = false) {
            tunerError = ""
            updateTunerViews()
            startTunerMic()
        }.apply { visibility = View.GONE }
        tuneCard.addView(
            retryButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(14), 0, 0) },
        )
        content.addView(
            tuneCard,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(16), 0, 0) },
        )

        content.addView(
            text(
                "Afinação", 13f, pal.faint, bold = true,
                spacing = 0.08f,
            ).apply {
                text = text.toString().uppercase(I18n.locale())
                setPadding(dp(2), dp(22), dp(2), dp(9))
            },
        )
        val chipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val chipViews = mutableListOf<TextView>()
        for (tuning in TunerLogic.tunings) {
            val chip = text(tuning.namePt, 14f, paper).apply {
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                setPadding(dp(14), dp(11), dp(14), dp(11))
                background = rounded(pal.card, 999, pal.line)
                setOnClickListener {
                    if (tunerMode != tuning.id) {
                        tunerMode = tuning.id
                        saveTunerPrefs()
                        clearTunerReading()
                        updateTunerViews()
                    }
                }
            }
            chipViews.add(chip)
            chipsRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, 0, dp(8), 0) },
            )
        }
        val chipsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, dp(8), dp(4))
            addView(chipsRow)
        }
        content.addView(chipsScroll)
        // A afinação guardada aparece sem precisar rolar.
        chipsScroll.post {
            val selected = TunerLogic.tunings.indexOfFirst {
                it.id == tunerMode
            }
            if (selected > 0 && selected < chipViews.size) {
                chipsScroll.scrollTo(
                    maxOf(0, chipViews[selected].left - dp(16)), 0,
                )
            }
        }

        content.addView(
            text(
                "A4", 13f, pal.faint, bold = true, spacing = 0.08f,
            ).apply {
                text = text.toString().uppercase(I18n.locale())
                setPadding(dp(2), dp(18), dp(2), dp(9))
            },
        )
        val a4Card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(pal.card, 18, pal.line)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val a4Texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        a4Texts.addView(text("Referência", 15f, paper, bold = true))
        a4Texts.addView(
            text("Padrão 440 Hz", 12.5f, muted).apply {
                setPadding(0, dp(3), 0, 0)
            },
        )
        a4Card.addView(
            a4Texts,
            LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            ),
        )
        fun stepButton(label: String, description: String, delta: Int) =
            text(label, 22f, paper, bold = true).apply {
                gravity = Gravity.CENTER
                minWidth = dp(48)
                minHeight = dp(48)
                background = rounded(pal.card2, 999, pal.line)
                contentDescription = I18n.tr(description)
                setOnClickListener {
                    val next = TunerLogic.stepA4(tunerA4, delta)
                    if (next != tunerA4) {
                        tunerA4 = next
                        saveTunerPrefs()
                        clearTunerReading()
                        updateTunerViews()
                    }
                }
            }
        a4Card.addView(
            stepButton("-", "Diminuir referência A4", -1),
        )
        val a4Value = text("", 16f, paper, bold = true).apply {
            gravity = Gravity.CENTER
            minWidth = dp(72)
        }
        a4Card.addView(a4Value)
        a4Card.addView(
            stepButton("+", "Aumentar referência A4", 1),
        )
        content.addView(a4Card)

        content.addView(
            text(
                "O microfone só liga nesta aba. Nada é gravado " +
                    "nem enviado. Sem som, nenhuma nota é inventada.",
                13f, muted,
            ).apply {
                setLineSpacing(0f, 1.45f)
                setPadding(dp(2), dp(16), dp(2), 0)
            },
        )

        tunerViews = TunerViews(
            state, note, freq, cents, meter,
            stringViews, stringNames, stringLabels,
            chipViews, a4Value, permissionCard, tuneCard,
            retryButton,
        )
        updateTunerViews()
    }

    private fun updateTunerViews() {
        val views = tunerViews ?: return
        val tuning = tunerTuning()
        val selected = TunerLogic.sanitizeString(tunerSelectedString)
        val selectedLabel = if (selected >= 0) {
            tuning.stringsLabel[selected]
        } else {
            ""
        }
        views.state.text = when (tunerError) {
            "sem-permissao" -> I18n.tr(
                "Sem permissão do microfone o afinador não escuta. " +
                    "A permissão pode ser revogada nos ajustes " +
                    "do celular.",
            )
            "interno-indisponivel" -> I18n.tr(
                "O microfone interno do celular está indisponível. " +
                    "O afinador não captura por fone, pedal " +
                    "Bluetooth ou USB.",
            )
            "leitura-falhou" -> I18n.tr(
                "A leitura do microfone interno falhou. Toque em " +
                    "tentar de novo ou saia e volte para esta aba.",
            )
            else -> when {
                tunerHeard && tunerInTune -> I18n.tr("Afinado.")
                tunerHeard && selected >= 0 -> I18n.tr(
                    "Ouvindo. Alvo fixo na corda $selectedLabel.",
                )
                tunerHeard && tunerAutoString >= 0 -> I18n.tr(
                    "Ouvindo. Corda " +
                        "${tuning.stringsLabel[tunerAutoString]} " +
                        "detectada.",
                )
                tunerHeard -> I18n.tr("Ouvindo.")
                selected >= 0 -> I18n.tr(
                    "Sem som ainda. Toque a corda $selectedLabel " +
                        "perto do celular. Alvo fixo.",
                )
                else -> I18n.tr(
                    "Sem som ainda. Toque uma corda perto do celular.",
                )
            }
        }
        views.note.text = when {
            tunerHeard && tunerNote.isNotBlank() -> tunerNote
            selected >= 0 -> selectedLabel
            else -> "· ·"
        }
        views.note.setTextColor(
            if (tunerHeard && tunerInTune) tunerGreen() else paper,
        )
        views.freq.text = if (tunerHeard) {
            String.format(I18n.locale(), "%.1f", tunerFreq) + " Hz"
        } else {
            ""
        }
        views.cents.text = if (tunerHeard) {
            val rounded = kotlin.math.round(tunerCents).toInt()
            val sign = if (rounded > 0) "+" else ""
            "$sign$rounded cents"
        } else {
            ""
        }
        views.cents.setTextColor(
            if (tunerInTune) tunerGreen() else redSoft,
        )
        views.meter.heard = tunerHeard
        views.meter.cents = tunerCents

        val active = when {
            selected >= 0 -> selected
            tunerHeard -> tunerAutoString
            else -> -1
        }
        for (index in 0..5) {
            val label = tuning.stringsLabel[index]
            val cell = views.strings[index]
            val nameView = views.stringNames[index]
            val labelView = views.stringLabels[index]
            nameView.text = label.filter { !it.isDigit() }
            labelView.text = label
            when {
                index == selected -> {
                    cell.background = rounded(red, 17)
                    nameView.setTextColor(Color.WHITE)
                    labelView.setTextColor(Color.WHITE)
                }
                index == active -> {
                    cell.background = rounded(
                        if (focada) pal.card else pal.card2, 17, red,
                    )
                    nameView.setTextColor(redSoft)
                    labelView.setTextColor(muted)
                }
                else -> {
                    cell.background = rounded(
                        if (focada) pal.card else pal.card2, 17,
                        pal.line,
                    )
                    nameView.setTextColor(paper)
                    labelView.setTextColor(muted)
                }
            }
            cell.isSelected = index == active
            cell.contentDescription = I18n.tr(
                when {
                    index == selected ->
                        "Corda $label, alvo fixo. Toque para " +
                            "voltar ao automático."
                    index == active ->
                        "Corda $label detectada. Toque para " +
                            "fixar o alvo."
                    else ->
                        "Corda $label. Toque para fixar o alvo."
                },
            )
        }
        for ((index, chip) in views.chips.withIndex()) {
            val isSelected = TunerLogic.tunings[index].id == tunerMode
            chip.background = if (isSelected) {
                rounded(red, 999)
            } else {
                rounded(pal.card, 999, pal.line)
            }
            chip.setTextColor(if (isSelected) Color.WHITE else paper)
            chip.typeface = Typeface.create(
                Typeface.DEFAULT,
                if (isSelected) Typeface.BOLD else Typeface.NORMAL,
            )
            chip.isSelected = isSelected
        }
        views.a4Value.text = "$tunerA4 Hz"
        views.permissionCard.visibility =
            if (tunerError == "sem-permissao") {
                View.VISIBLE
            } else {
                View.GONE
            }
        views.tuneCard.alpha =
            if (tunerError == "sem-permissao") 0.35f else 1f
        views.retryButton.visibility =
            if (tunerError == "interno-indisponivel" ||
                tunerError == "leitura-falhou"
            ) {
                View.VISIBLE
            } else {
                View.GONE
            }
    }

    /**
     * Entrar na aba Afinador é o único momento em que a
     * permissão do microfone é pedida sem toque, e o
     * microfone só liga aqui, com a aba aberta.
     */
    private fun enterTunerTab() {
        if (destroying || tab != "Afinador") return
        if (hasMicPermission()) {
            if (tunerError == "sem-permissao") tunerError = ""
            updateTunerViews()
            startTunerMic()
        } else {
            tunerError = "sem-permissao"
            updateTunerViews()
            if (!tunerPermissionAsked) {
                tunerPermissionAsked = true
                requestMicPermission()
            }
        }
    }

    /** Sair da aba Afinador para o microfone na hora. */
    private fun leaveTunerTab() {
        stopTunerMic()
        tunerPermissionAsked = false
        tunerError = ""
        tunerViews = null
    }

    private fun requestMicPermission() {
        tunerPermissionAsked = true
        try {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                reqMicPerm,
            )
        } catch (_: Throwable) {
            tunerError = "sem-permissao"
            updateTunerViews()
        }
    }

    private fun startTunerMic() {
        if (destroying || tab != "Afinador") return
        if (!hasMicPermission()) {
            tunerError = "sem-permissao"
            updateTunerViews()
            return
        }
        if (tunerMic?.isRunning == true) return
        val mic = TunerMic(
            this,
            onSamples = { samples -> onTunerSamples(samples) },
            onError = { code ->
                window.decorView.post {
                    if (destroying || tab != "Afinador") return@post
                    tunerError = code
                    clearTunerReading()
                    updateTunerViews()
                }
            },
        )
        tunerMic = mic
        if (mic.start()) {
            tunerError = ""
            updateTunerViews()
        }
    }

    private fun stopTunerMic() {
        tunerMic?.stop()
        tunerMic = null
        clearTunerReading()
    }

    private fun onTunerSamples(samples: FloatArray) {
        if (destroying || tab != "Afinador") return
        val mode = tunerMode
        val selected = TunerLogic.sanitizeString(tunerSelectedString)
        val a4 = tunerA4
        val request = JSONObject()
            .put("cmd", "tuner_detect")
            .put("sample_rate", TunerMic.SAMPLE_RATE)
            .put("a4", a4.toDouble())
            .put("tuning_mode", TunerLogic.coreMode(mode, selected))
        val array = JSONArray()
        for (sample in samples) array.put(sample.toDouble())
        request.put("samples", array)
        if (selected >= 0) {
            request.put("selected_string", selected)
        }
        val out = RustCore.command(request)
        window.decorView.post {
            // Leitura de afinação, corda ou referência antiga
            // não pinta a tela depois da troca.
            if (destroying || tab != "Afinador") return@post
            if (mode != tunerMode || a4 != tunerA4 ||
                selected != TunerLogic.sanitizeString(
                    tunerSelectedString,
                )
            ) {
                return@post
            }
            val reading = out.optJSONObject("reading")
            if (!out.optBoolean("ok") ||
                !out.optBoolean("detected") || reading == null
            ) {
                clearTunerReading()
                updateTunerViews()
                return@post
            }
            val target = reading.optJSONObject("target")
            tunerHeard = true
            tunerFreq = reading.optDouble("freq_hz", 0.0)
            tunerCents = reading.optDouble("display_cents", 0.0)
            tunerInTune = reading.optBoolean("in_tune")
            tunerAutoString = target?.optInt("string_index", -1) ?: -1
            tunerTargetLabel = target?.optString("target_label", "") ?: ""
            tunerNote = if (target != null &&
                tunerTargetLabel.isNotBlank()
            ) {
                tunerTargetLabel
            } else {
                reading.optString("note_label", "")
            }
            updateTunerViews()
        }
    }

    /**
     * Barra flutuante inteligente do celular: desconectado
     * Conectar, Afinador e Ajustes, conectado as cinco abas,
     * item novo entrando com animação suave de 500 ms. Com
     * cinco itens o rótulo diminui um pouco e quebra em vez
     * de cortar, nos três idiomas.
     */
    private fun bottomNav(): View {
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = rounded(pal.bar, 999, pal.line)
            elevation = if (oled) 0f else dp(14).toFloat()
            clipToOutline = true
            setPadding(dp(7), dp(7), dp(7), dp(7))
        }
        val items = navItems()
        for (name in items) {
            val active = tab == name || (name == "Conectar" && tab == "Pedal")
            val fg = if (active) Color.WHITE else navInactive
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = if (active) rounded(red, 999) else null
                setPadding(dp(4), dp(8), dp(4), dp(8))
                minimumHeight = dp(48)
                contentDescription = I18n.tr(name)
                isSelected = active
                setOnClickListener { navTap(name) }
                if (name !in prevNavIds && prevNavIds.isNotEmpty()) {
                    alpha = 0f
                    translationY = dp(12).toFloat()
                    scaleX = 0.82f
                    scaleY = 0.82f
                    animate().alpha(1f).translationY(0f)
                        .scaleX(1f).scaleY(1f)
                        .setDuration(500).start()
                }
            }
            item.addView(
                NavIconView(name, fg),
                LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                },
            )
            item.addView(
                text(
                    name,
                    if (items.size >= 5) 11f else 12f,
                    fg, bold = true,
                ).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(3), 0, 0)
                    maxLines = 2
                },
            )
            nav.addView(
                item,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply { setMargins(dp(2), 0, dp(2), 0) },
            )
        }
        prevNavIds = items.toSet()
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
        ).apply { setMargins(dp(16), 0, dp(16), dp(16)) }
        nav.layoutParams = lp
        return nav
    }

    /** Chave liga e desliga das prévias, alvo de 48dp. */
    private inner class SwitchView(
        private val on: Boolean,
        private val focadaSize: Boolean,
    ) : View(this) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(dp(52), dp(48))
        }

        override fun onDraw(canvas: Canvas) {
            val trackW = dp(if (focadaSize) 52 else 40).toFloat()
            val trackH = dp(if (focadaSize) 30 else 23).toFloat()
            val left = (width - trackW) / 2f
            val top = (height - trackH) / 2f
            fill.color = if (on) red else pal.line
            canvas.drawRoundRect(
                RectF(left, top, left + trackW, top + trackH),
                trackH / 2f,
                trackH / 2f,
                fill,
            )
            val knobR = trackH / 2f - dp(3)
            val cx = if (on) {
                left + trackW - dp(3) - knobR
            } else {
                left + dp(3) + knobR
            }
            fill.color = Color.WHITE
            canvas.drawCircle(cx, height / 2f, knobR, fill)
        }
    }

    private fun presetCard(): View {
        // Palco limpo: cartão plano branco, selo circular do
        // banco e slot, nome, metadados e faixa de alterado com
        // desfazer dentro do cartão, como na prévia C.
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 20, pal.line)
            elevation = if (oled || focada) 0f else dp(2).toFloat()
            setPadding(dp(22), dp(22), dp(22), dp(22))
            if (source == Source.MEMORIA) alpha = 0.75f
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        head.addView(
            text(slotLabel(slotIndex), 19f, redSoft, bold = true).apply {
                gravity = Gravity.CENTER
                background = rounded(
                    if (lightTheme) {
                        Color.argb(23, 224, 35, 46)
                    } else {
                        Color.argb(36, 224, 35, 46)
                    },
                    999,
                    red,
                )
                minWidth = dp(52)
                minHeight = dp(52)
            },
            LinearLayout.LayoutParams(dp(52), dp(52)),
        )
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        if (source == Source.MEMORIA) {
            titles.addView(
                text(
                    if (lastReadAt <= 0L) {
                        "ÚLTIMO PRESET LIDO · em leitura anterior"
                    } else {
                        "ÚLTIMO PRESET LIDO · em " +
                            lastReadWhen().uppercase(I18n.locale())
                    },
                    11f,
                    redSoft,
                    bold = true,
                    spacing = 0.12f,
                ),
            )
        }
        titles.addView(
            text(presetName, 21f, paper, bold = true).apply {
                setPadding(0, dp(2), 0, dp(4))
            },
        )
        val ampIndex = PresetGuard.normalize(presetBytes)[5]
            .coerceIn(0, 8)
        val cabIndex = PresetGuard.normalize(presetBytes)[17]
            .coerceIn(0, 8)
        val meta = "Preset atual · Banco ${slotIndex / 4 + 1}, " +
            "slot ${'A' + (slotIndex % 4)}\n" +
            "Amp ${ampIndex + 1} ${ampNames[ampIndex]} · " +
            "Cab $cabIndex ${cabNames[cabIndex]}"
        titles.addView(text(meta, 13f, muted))
        val sub = when (source) {
            Source.MEMORIA ->
                "Preset %s, lido do seu pedal. É memória, não o estado atual. Salvar no pedal só depois de reconectar."
                    .format(slotLabel(slotIndex))
            Source.BIBLIOTECA ->
                if (dirty()) {
                    "Preset da biblioteca, alterado e ainda não gravado no pedal."
                } else {
                    "Preset da biblioteca local deste aparelho. Salvar grava num slot do pedal, com backup antes."
                }
            Source.DEMO -> "Demonstração. Não veio do seu pedal"
            else ->
                if (dirty()) {
                    "Alterado e ainda não gravado. O som já mudou no pedal, salvar guarda no slot %s."
                        .format(slotLabel(slotIndex))
                } else {
                    "Lido do pedal. Backup automático antes de gravar."
                }
        }
        titles.addView(
            text(sub, 13f, subText).apply {
                setPadding(0, dp(6), 0, 0)
            },
        )
        head.addView(
            titles,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ),
        )
        card.addView(head)
        if (dirty() && source != Source.MEMORIA &&
            source != Source.DESCONECTADO
        ) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(
                    if (lightTheme) {
                        Color.argb(23, 224, 35, 46)
                    } else {
                        Color.argb(36, 224, 35, 46)
                    },
                    15,
                    red,
                )
                setPadding(dp(13), dp(6), dp(8), dp(6))
            }
            row.addView(
                text(
                    "Alterado, ainda não gravado no pedal.",
                    13.5f,
                    paper,
                    bold = true,
                ),
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ),
            )
            row.addView(
                text("Desfazer", 13.5f, redSoft, bold = true).apply {
                    gravity = Gravity.CENTER
                    minimumHeight = dp(48)
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    contentDescription = I18n.tr("Desfazer")
                    setOnClickListener { undoEdits() }
                },
            )
            card.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(14), 0, 0) },
            )
        }
        return card
    }

    private data class Block(
        val title: String,
        val label: String,
        val fraction: Float,
        val byteIndex: Int,
        val max: Int,
        val switchIndex: Int?,
    )

    // Nomes do manual que acompanha o pedal de firmware 96,
    // documentados na fonte aberta. Número e nome juntos na
    // tela, porque a conferência ouvindo posição por posição
    // no pedal ainda está pendente.
    private val ampNames = listOf(
        "UWE-Twins 335", "Archetype_C_W", "TH-Mars VM410",
        "Friedman 100", "Brit Plex 50", "Mars FD Hundred",
        "Pea V 534", "Diesel_Hagan_6", "EVH 5150 III 100S EL34",
    )
    private val cabNames = listOf(
        "desligado", "VHT Deliverance 4x12", "Sperimental 4x12",
        "Electrovoice 2x10", "Mesa Boogie 4x12",
        "Fender Champ 1x8", "Fender Pr Junior 1x10",
        "Marshall 1960V30 4x12", "Diezel V30 4x12",
    )

    private fun loadLocalNames() {
        val raw = prefs
            .safeString("nomes_locais", null) ?: return
        try {
            val obj = JSONObject(raw)
            for (key in obj.keys()) {
                val slot = key.toIntOrNull() ?: continue
                val nome = obj.optString(key, "").trim().take(80)
                if (slot in 0..35 && nome.isNotBlank()) {
                    localNames[slot] = nome
                }
            }
        } catch (_: Exception) {
            localNames.clear()
        }
    }

    private fun saveLocalNames() {
        val obj = JSONObject()
        localNames.forEach { (slot, nome) -> obj.put(slot.toString(), nome) }
        prefs.edit()
            .putString("nomes_locais", obj.toString()).apply()
    }

    private fun displayPresetName(slot: Int): String =
        localNames[slot] ?: "Preset %s do pedal".format(slotLabel(slot))

    private fun blocks(): List<Block> {
        val b = PresetGuard.normalize(presetBytes)
        fun typed(field: String, raw: Int): String {
            val names = when (field) {
                "mod" -> listOf("chorus", "phaser", "tremolo")
                "delay" -> listOf("analog", "tape", "dual")
                else -> listOf("sala", "mola", "nuvem")
            }
            val zone = PresetGuard.typedZone(raw)
            val pos = PresetGuard.typedPosition(raw)
            return if (pos >= 40 && zone < 2) {
                "${names[zone]} (zona morta)"
            } else if (demo && field == "mod" && raw == 20) {
                "chorus"
            } else if (demo && field == "reverb" && raw == 20) {
                "sala"
            } else {
                "${names[zone]} ${pos + 1}"
            }
        }
        return listOf(
            Block(
                "GATE",
                when {
                    b[4] == 0 -> "desligado"
                    demo && b[4] == 15 -> "suave"
                    else -> "${b[4]}"
                },
                b[4] / 127f, 4, 127, null,
            ),
            Block(
                "AMP",
                "%d %s".format(b[5] + 1, ampNames.getOrElse(b[5]) { "amp" }),
                b[5] / 8f, 5, 8, 0,
            ),
            Block(
                "CAB IR",
                if (b[17] == 0) {
                    "desligado"
                } else {
                    "%d %s".format(b[17], cabNames.getOrElse(b[17]) { "cab" })
                },
                b[17] / 8f, 17, 8, null,
            ),
            Block("MOD", typed("mod", b[11]), b[11] / 127f, 11, 127, 1),
            Block(
                "DELAY",
                if (demo && b[14] == 40) "320 ms" else "tempo ${b[14]}",
                b[14] / 127f, 14, 127, 2,
            ),
            Block("REVERB", typed("reverb", b[15]), b[15] / 127f, 15, 127, 3),
        )
    }

    /** Seletor discreto de posições: amp 1 a 9 e cab 0 a 8. */
    private fun isDiscrete(block: Block): Boolean =
        block.byteIndex == 5 || block.byteIndex == 17

    /** Bloco com tipo em zonas: Mod e Reverb, 44 por tipo. */
    private fun isTyped(block: Block): Boolean =
        block.byteIndex == 11 || block.byteIndex == 15

    /**
     * Estado ligado de cada bloco. Amp, Mod, Delay e Reverb têm
     * chave própria. Gate e Cab desligam com valor zero.
     */
    private fun blockOn(block: Block): Boolean {
        val b = PresetGuard.normalize(presetBytes)
        return when {
            block.switchIndex != null -> b[block.switchIndex] != 0
            block.byteIndex == 4 -> b[4] != 0
            block.byteIndex == 17 -> b[17] != 0
            else -> true
        }
    }

    private fun blockToggleLabel(block: Block): String {
        val name = when (block.title) {
            "GATE" -> "Gate"
            "AMP" -> "Amp"
            "CAB IR" -> "Cab IR"
            "MOD" -> "Mod"
            "DELAY" -> "Delay"
            else -> "Reverb"
        }
        return if (blockOn(block)) {
            "$name ligado. Toque duplo para desligar."
        } else {
            "$name desligado. Toque duplo para ligar."
        }
    }

    /**
     * Liga e desliga a modificação do bloco, caminho principal
     * do toque duplo nas duas interfaces. A chave continua
     * existindo onde já estava. Gate e Cab guardam o último
     * valor para voltar igual ao religar.
     */
    private fun toggleBlock(block: Block) {
        if (source == Source.MEMORIA ||
            source == Source.DESCONECTADO
        ) {
            return
        }
        presetBytes = PresetGuard.normalize(presetBytes)
        when {
            block.switchIndex != null -> {
                val i = block.switchIndex
                presetBytes[i] = if (presetBytes[i] == 0) 1 else 0
                sendLive(switchIndex = i)
            }
            block.byteIndex == 4 -> {
                if (presetBytes[4] != 0) {
                    lastGateValue = presetBytes[4]
                    presetBytes[4] = 0
                } else {
                    presetBytes[4] = lastGateValue.coerceIn(1, 127)
                }
                sendLive(switchIndex = null)
            }
            block.byteIndex == 17 -> {
                if (presetBytes[17] != 0) {
                    lastCabValue = presetBytes[17]
                    presetBytes[17] = 0
                } else {
                    presetBytes[17] = lastCabValue.coerceIn(1, 8)
                }
                sendLive(switchIndex = null)
            }
            else -> return
        }
        CrashCapture.breadcrumb("toque duplo no bloco ${block.title}")
        postRender()
    }

    /**
     * Gesto da rodinha com precisão por tipo de bloco. Discreto
     * pede arrasto controlado por posição, com histerese. Tipo
     * em zonas anda devagar para parar no tipo certo. Contínuo
     * de 0 a 127 segue suave, sem pulo. Afastar o dedo para o
     * lado vira ajuste fino em todos, sem salto ao trocar.
     */
    private fun knobGestureFor(
        block: Block,
        startX: Float,
        startY: Float,
    ): KnobGesture {
        val start = PresetGuard.normalize(presetBytes)[block.byteIndex]
            .coerceIn(0, block.max)
        return when {
            isDiscrete(block) -> KnobGesture(
                start, block.max,
                stepPx = dp(30).toFloat(),
                fineStepPx = dp(58).toFloat(),
                fineDistancePx = dp(64).toFloat(),
                hysteresisPx = dp(12).toFloat(),
                startX, startY,
            )
            isTyped(block) -> KnobGesture(
                start, block.max,
                stepPx = dp(6).toFloat(),
                fineStepPx = dp(16).toFloat(),
                fineDistancePx = dp(64).toFloat(),
                hysteresisPx = dp(3).toFloat(),
                startX, startY,
            )
            else -> KnobGesture(
                start, block.max,
                stepPx = dp(2).toFloat() + 0.5f,
                fineStepPx = dp(9).toFloat(),
                fineDistancePx = dp(64).toFloat(),
                hysteresisPx = dp(1).toFloat(),
                startX, startY,
            )
        }
    }

    /** Detente tátil e visual ao passar de posição ou de tipo. */
    private fun detentTick(view: View, knob: KnobView) {
        try {
            view.performHapticFeedback(
                HapticFeedbackConstants.CLOCK_TICK,
            )
        } catch (_: Throwable) {
        }
        knob.animate().cancel()
        knob.scaleX = 1.04f
        knob.scaleY = 1.04f
        knob.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
    }

    /** Botões menos e mais discretos, um passo por toque. */
    private fun stepButton(label: String, desc: String, action: () -> Unit): View =
        text(label, 20f, muted, bold = true).apply {
            gravity = Gravity.CENTER
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            contentDescription = I18n.tr(desc)
            setOnClickListener { action() }
        }

    private fun stepBlock(block: Block, delta: Int) {
        if (source == Source.MEMORIA ||
            source == Source.DESCONECTADO
        ) {
            return
        }
        presetBytes = PresetGuard.normalize(presetBytes)
        val next = KnobGesture.stepped(
            presetBytes[block.byteIndex].coerceIn(0, block.max),
            delta,
            block.max,
        )
        if (next == presetBytes[block.byteIndex]) return
        presetBytes[block.byteIndex] = next
        if (block.byteIndex == 5) presetBytes[0] = 1
        if (block.byteIndex == 4 && next != 0) lastGateValue = next
        if (block.byteIndex == 17 && next != 0) lastCabValue = next
        sendLive(switchIndex = null)
        postRender()
    }

    private fun blockView(block: Block): View {
        val off = !blockOn(block)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(pal.card, 20, pal.line)
            if (wide()) {
                setPadding(dp(10), dp(18), dp(10), dp(14))
            } else {
                setPadding(dp(6), dp(18), dp(6), dp(14))
            }
            alpha = if (off) 0.45f else 1f
            contentDescription = I18n.tr(blockToggleLabel(block))
        }
        box.addView(text(block.title, 12f, muted, bold = true, spacing = 0.09f))
        val labelView = text(block.label, 11.5f, pal.faint).apply {
            setPadding(dp(6), dp(2), dp(6), dp(4))
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = I18n.tr("Digitar valor de ${block.title}")
            setOnClickListener {
                if (source != Source.MEMORIA && source != Source.DESCONECTADO) {
                    // Amp se digita de 1 a 9, como aparece na tela.
                    if (block.byteIndex == 5) {
                        editValue(block.title, block.byteIndex, 1, 9) { it - 1 }
                    } else {
                        editValue(block.title, block.byteIndex, 0, block.max) { it }
                    }
                }
            }
        }
        box.addView(labelView)
        val knob = KnobView(
            block.fraction,
            if (wide()) 100 else 84,
            detents = if (isDiscrete(block)) block.max + 1 else 0,
        )
        box.addView(knob)
        if (isDiscrete(block)) {
            // Menos e mais discretos nos seletores de posição,
            // um passo por toque, sem encher a tela.
            val steps = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            steps.addView(stepButton("−", "Diminuir ${block.title}") {
                stepBlock(block, -1)
            })
            steps.addView(stepButton("+", "Aumentar ${block.title}") {
                stepBlock(block, 1)
            })
            box.addView(steps)
        }
        if (block.switchIndex != null) {
            val switchIndex = block.switchIndex
            val isOn = PresetGuard.normalize(presetBytes)[switchIndex] != 0
            box.addView(
                SwitchView(isOn, focadaSize = false).apply {
                    contentDescription = I18n.tr(
                        "${block.title} " +
                            if (isOn) "ligado" else "desligado",
                    )
                    setOnClickListener {
                        if (source != Source.MEMORIA &&
                            source != Source.DESCONECTADO
                        ) {
                            presetBytes =
                                PresetGuard.normalize(presetBytes)
                            presetBytes[switchIndex] =
                                if (presetBytes[switchIndex] == 0) 1 else 0
                            sendLive(switchIndex = switchIndex)
                            postRender()
                        }
                    }
                },
                LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                },
            )
        }
        var startX = 0f
        var startY = 0f
        var startValue = 0
        var moved = false
        var gesture: KnobGesture? = null
        var lastZone = PresetGuard.typedZone(
            PresetGuard.normalize(presetBytes)[block.byteIndex],
        )
        box.setOnTouchListener { v, event ->
            if (source == Source.MEMORIA || source == Source.DESCONECTADO) {
                return@setOnTouchListener false
            }
            try {
                presetBytes = PresetGuard.normalize(presetBytes)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        CrashCapture.breadcrumb(
                            "arrasto do bloco ${block.title}",
                        )
                        // Trava a rolagem da tela até soltar o
                        // botão, para diminuir não descer a página.
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        draggingControl = true
                        startX = event.x
                        startY = event.y
                        startValue = presetBytes[block.byteIndex]
                            .coerceIn(0, block.max)
                        moved = false
                        gesture = knobGestureFor(block, startX, startY)
                        lastZone = PresetGuard.typedZone(startValue)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        // Vertical muda o valor com a conta
                        // incremental de KnobGesture: passo por
                        // tipo de bloco, histerese na inversão e
                        // ajuste fino afastando para o lado sem
                        // salto. Tremida não muda posição.
                        if (kotlin.math.abs(event.x - startX) > dp(12) ||
                            kotlin.math.abs(event.y - startY) > dp(12)
                        ) {
                            moved = true
                        }
                        val g = gesture ?: knobGestureFor(
                            block, startX, startY,
                        ).also { gesture = it }
                        val next = g.onMove(event.x, event.y)
                        if (next != startValue) moved = true
                        if (g.lastSteps != 0 &&
                            (isDiscrete(block) ||
                                (isTyped(block) &&
                                    PresetGuard.typedZone(next) != lastZone))
                        ) {
                            detentTick(v, knob)
                        }
                        lastZone = PresetGuard.typedZone(next)
                        if (next != presetBytes[block.byteIndex]) {
                            presetBytes[block.byteIndex] = next
                            // Atualiza só este bloco no arrasto.
                            knob.fraction = if (block.max == 0) {
                                0f
                            } else {
                                next / block.max.toFloat()
                            }
                            knob.invalidate()
                            val label = blocks()
                                .firstOrNull { it.title == block.title }
                                ?.label ?: next.toString()
                            labelView.text = I18n.tr(label)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        CrashCapture.breadcrumb(
                            "soltar do bloco ${block.title}",
                        )
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        draggingControl = false
                        var toggled = false
                        if (event.actionMasked == MotionEvent.ACTION_UP &&
                            !moved
                        ) {
                            // Toque simples não faz nada aqui. O
                            // segundo toque rápido no mesmo bloco
                            // liga e desliga a modificação, sem
                            // precisar da chave.
                            if (blockDoubleTap.tap(
                                    block.byteIndex,
                                    event.eventTime,
                                )
                            ) {
                                toggleBlock(block)
                                toggled = true
                            }
                        } else if (moved &&
                            presetBytes[block.byteIndex] != startValue
                        ) {
                            if (block.byteIndex == 5) presetBytes[0] = 1
                            if (block.byteIndex == 4 &&
                                presetBytes[4] != 0
                            ) {
                                lastGateValue = presetBytes[4]
                            }
                            if (block.byteIndex == 17 &&
                                presetBytes[17] != 0
                            ) {
                                lastCabValue = presetBytes[17]
                            }
                            sendLive(switchIndex = null)
                        }
                        if (moved) blockDoubleTap.reset()
                        v.performClick()
                        // Redesenha depois que o toque termina de
                        // ser entregue, nunca trocando a vista no
                        // meio do gesto.
                        if (moved || toggled || renderPending) {
                            renderPending = false
                            postRender()
                        }
                        true
                    }
                    else -> false
                }
            } catch (e: Throwable) {
                // Gesto nenhum derruba o app: solta a trava,
                // guarda o motivo e avisa uma vez.
                draggingControl = false
                try {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                } catch (_: Throwable) {
                }
                try {
                    addDiagnostic(
                        "Erro ao ajustar ${block.title}: ${e.message}",
                    )
                } catch (_: Throwable) {
                }
                safeToast(
                    "Não consegui ajustar ${block.title}: ${e.message}",
                )
                postRender()
                true
            }
        }
        return box
    }

    /** Digitar o número do parâmetro tocando no valor. */
    private fun editValue(
        title: String,
        byteIndex: Int,
        min: Int,
        max: Int,
        toByte: (Int) -> Int,
    ) {
        presetBytes = PresetGuard.normalize(presetBytes)
        val current = if (byteIndex == 5) presetBytes[byteIndex] + 1 else presetBytes[byteIndex]
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(current.toString())
            setSelection(text.length)
            hint = I18n.tr("$min a $max")
            setTextColor(paper)
            setHintTextColor(muted)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(text("Valor de $min a $max", 13f, subText))
            addView(input)
        }
        try {
            if (!isFinishing && !isDestroyed) {
                val dialog = AlertDialog.Builder(this)
                dialog.setTitle(I18n.tr(title))
                dialog.setView(box)
                dialog.setPositiveButton(I18n.tr("Aplicar")) { _, _ ->
                    val typed = input.text.toString().trim().toIntOrNull()
                    if (typed == null) {
                        safeToast("Digite um número de $min a $max. Nada mudou.")
                    } else {
                        val limited = typed.coerceIn(min, max)
                        if (limited != typed) {
                            safeToast("Valor limitado para $limited, faixa de $min a $max.")
                        }
                        CrashCapture.breadcrumb(
                            "valor digitado de $title",
                        )
                        presetBytes = PresetGuard.normalize(presetBytes)
                        presetBytes[byteIndex] =
                            toByte(limited).coerceIn(0, 127)
                        if (byteIndex == 5) presetBytes[0] = 1
                        sendLive(switchIndex = null)
                        postRender()
                    }
                }
                dialog.setNegativeButton(I18n.tr("Cancelar"), null)
                dialog.showSafely()
                input.requestFocus()
            }
        } catch (e: Throwable) {
            addDiagnostic("Erro ao abrir o campo de valor: ${e.message}")
            safeToast("Não consegui abrir o campo de valor: ${e.message}")
        }
    }

    /**
     * Ajuste ao vivo no pedal conectado, escrita volátil provada
     * nas fontes: bloco de botões ou chave do bloco. Não grava no
     * slot, isso é o Salvar, com backup e leitura de volta.
     */
    private fun sendLive(switchIndex: Int?) {
        if (source != Source.PEDAL || !ble.ready || writingPedal) return
        if (readingPedal) {
            CrashCapture.breadcrumb("envio ao vivo aguardando leitura")
            // Preset atual já está na tela enquanto os 36 leem.
            // O ajuste fica local e vai ao pedal quando a
            // leitura fechar, sem disputar a fila Bluetooth.
            pendingLiveAfterRead = true
            return
        }
        CrashCapture.breadcrumb("envio ao vivo início")
        presetBytes = PresetGuard.normalize(presetBytes)
        ble.writeLive(bytesToByteArray(presetBytes), switchIndex) { result ->
            result.onFailure { e ->
                CrashCapture.breadcrumb("envio ao vivo falhou")
                // Um aviso por vez: arrastar de novo com o pedal
                // sem responder não empilha avisos na tela.
                val now = System.currentTimeMillis()
                if (now - lastLiveToastAt > 5_000L) {
                    lastLiveToastAt = now
                    safeToast(
                        "Não consegui enviar o ajuste ao pedal: ${e.message}. " +
                            "A alteração continua na tela, sem gravar.",
                    )
                } else {
                    addDiagnostic(
                        "Ajuste ao vivo não enviado: ${e.message}",
                    )
                }
            }
        }
    }

    private fun undoEdits() {
        val original = originalBytes ?: return
        presetBytes = original.copyOf()
        render()
        if (source == Source.PEDAL && ble.ready) {
            ble.restoreLive(bytesToByteArray(presetBytes)) { result ->
                result.onFailure { e ->
                    Toast.makeText(
                        this,
                        I18n.tr("Desfiz na tela, mas o pedal não confirmou: ${e.message}"),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        Toast.makeText(this, I18n.tr("Alterações desfeitas."), Toast.LENGTH_SHORT).show()
    }

    private fun chainGrid(): View {
        val chain = GridLayout(this).apply {
            columnCount = 3
            rowCount = 2
            // Na memória a cadeia aparece apagada: é o que foi
            // lido antes, não o estado atual do pedal.
            if (source == Source.MEMORIA) alpha = 0.45f
        }
        for (block in blocks()) {
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(5), dp(5), dp(5), dp(5))
            }
            chain.addView(blockView(block), lp)
        }
        return chain
    }

    /**
     * Botão da tela Pedal: reconecta no último pedal, ou procura
     * um novo, e lê sozinho ao conectar. Sem passar por Ajustes
     * e sem etapa manual de testar leitura.
     */
    private fun connectFlow() {
        if (tab != "Pedal") goTab("Pedal")
        if (!reconnecting) startReconnect(auto = false)
    }

    private fun reconnectButtonLabel(): String = when {
        reconnecting -> "Reconectando no ${lastPedalLabel()}..."
        permissionNeeded -> "Permitir Bluetooth e reconectar"
        lastPedalAddress.isNotBlank() -> "Reconectar no ${lastPedalLabel()}"
        else -> "Procurar o Tank-G v2"
    }

    private fun memoryActions(vertical: Boolean): View {
        val actions = LinearLayout(this).apply {
            orientation = if (vertical) {
                LinearLayout.VERTICAL
            } else {
                LinearLayout.HORIZONTAL
            }
        }
        val reconnect = bigButton(reconnectButtonLabel(), primary = true) {
            connectFlow()
        }.apply { isEnabled = !reconnecting }
        val copy = bigButton("Editar cópia na biblioteca", primary = false) {
            val nome = "$presetName (cópia)"
            val items = libraryItems()
            items.put(JSONObject().put("nome", nome).put("bytes", bytesJson(presetBytes)))
            saveLibrary(items)
            presetName = nome
            originalBytes = presetBytes.copyOf()
            source = Source.BIBLIOTECA
            Toast.makeText(
                this,
                I18n.tr("Cópia guardada na biblioteca. Edite à vontade, o pedal não é tocado."),
                Toast.LENGTH_LONG,
            ).show()
            render()
        }
        if (vertical) {
            actions.addView(reconnect)
            actions.addView(copy)
        } else {
            actions.addView(
                reconnect,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f)
                    .apply { setMargins(0, 0, dp(5), 0) },
            )
            actions.addView(
                copy,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { setMargins(dp(5), 0, 0, 0) },
            )
        }
        return actions
    }

    /**
     * Desenho do Tank-G v2 desconectado. Palco limpo: pedal
     * branco com footswitches vermelhos. Focada: só contorno.
     */
    private inner class PedalDrawingView(
        private val connectedGlow: Boolean,
    ) : View(this) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        override fun onMeasure(w: Int, h: Int) {
            val widthDp = if (wide()) 340 else 300
            setMeasuredDimension(dp(widthDp), dp(widthDp * 19 / 32))
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val u = w / 320f
            fun rr(
                x: Float, y: Float, x2: Float, y2: Float, r: Float,
                paint: Paint,
            ) = canvas.drawRoundRect(
                RectF(x * u, y * u, x2 * u, y2 * u),
                r * u, r * u, paint,
            )
            if (focada) {
                stroke.color = pal.faint
                stroke.strokeWidth = 2.5f * u
                rr(30f, 34f, 290f, 156f, 20f, stroke)
                for (x in listOf(74f, 128f, 182f, 236f)) {
                    canvas.drawCircle(x * u, 72f * u, 15f * u, stroke)
                }
                fill.color = red
                canvas.drawCircle(268f * u, 58f * u, 5f * u, fill)
                for (x in listOf(56f, 134f, 212f)) {
                    rr(x, 116f, x + 58f, 134f, 9f, stroke)
                }
                return
            }
            // Corpo branco do pedal sobre o fundo arejado.
            fill.color = if (lightTheme) {
                Color.WHITE
            } else {
                pal.card2
            }
            rr(24f, 38f, 296f, 168f, 22f, fill)
            stroke.color = pal.line
            stroke.strokeWidth = 1.6f * u
            rr(24f, 38f, 296f, 168f, 22f, stroke)
            for (x in listOf(70f, 118f, 166f, 214f)) {
                fill.color = if (lightTheme) Color.WHITE else pal.card
                canvas.drawCircle(x * u, 66f * u, 13f * u, fill)
                stroke.color = pal.faint
                stroke.strokeWidth = 2f * u
                canvas.drawCircle(x * u, 66f * u, 13f * u, stroke)
                stroke.color = muted
                canvas.drawLine(
                    x * u, 66f * u, (x + 7f) * u, 57f * u, stroke,
                )
            }
            fill.color = Color.parseColor("#26221F")
            rr(238f, 52f, 272f, 78f, 5f, fill)
            label.color = if (connectedGlow) red else pal.faint
            label.textSize = 13f * u
            canvas.drawText("B2", 255f * u, 70f * u, label)
            fill.color = if (connectedGlow) red else pal.faint
            canvas.drawCircle(52f * u, 66f * u, 5f * u, fill)
            label.color = pal.faint
            label.textSize = 12f * u
            canvas.drawText("TANK-G v2", 160f * u, 112f * u, label)
            for ((i, x) in listOf(78f, 160f, 242f).withIndex()) {
                fill.color = if (lightTheme) Color.WHITE else pal.card
                canvas.drawCircle(x * u, 132f * u, 21f * u, fill)
                stroke.color = pal.faint
                stroke.strokeWidth = 2.2f * u
                canvas.drawCircle(x * u, 132f * u, 21f * u, stroke)
                fill.color = red
                fill.alpha = if (i == 1 && connectedGlow) 255 else 70
                canvas.drawCircle(x * u, 132f * u, 12.5f * u, fill)
                fill.alpha = 255
                label.textSize = 11f * u
                canvas.drawText(
                    "ABC"[i].toString(),
                    x * u,
                    166f * u,
                    label,
                )
            }
        }
    }

    /** Tela honesta de conexão, sem preset inventado. */
    private fun disconnectedCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(8), dp(4), dp(4))
        }
        card.addView(
            PedalDrawingView(connectedGlow = reconnecting).apply {
                contentDescription = "Tank-G v2"
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { gravity = Gravity.CENTER_HORIZONTAL },
        )
        val title = when {
            reconnecting -> "Reconectando no ${lastPedalLabel()}"
            permissionNeeded -> "Falta permissão de Bluetooth"
            else -> "Nenhum pedal conectado"
        }
        val body = when {
            reconnecting ->
                "Procurando o último pedal por tempo limitado. " +
                    "Ao conectar, o Tonka lê o preset atual e os 36 sozinho."
            permissionNeeded ->
                "O Android precisa da sua permissão para o Tonka " +
                    "procurar e conectar no pedal. Toque abaixo para " +
                    "permitir, sem sair desta tela."
            focada -> null
            lastPedalAddress.isNotBlank() ->
                "Último pedal: ${lastPedalLabel()}. Toque em reconectar " +
                    "e a leitura acontece sozinha ao conectar. " +
                    "A biblioteca continua funcionando sem o pedal."
            else ->
                "Conecte o Tank-G v2 para ler o preset atual e os " +
                    "36 guardados. Nada aqui é inventado sem o pedal."
        }
        if (!focada || reconnecting || permissionNeeded) {
            card.addView(
                text(
                    title,
                    if (focada) 21f else 27f,
                    paper,
                    bold = true,
                ).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(14), 0, dp(8))
                },
            )
        }
        if (body != null) {
            card.addView(
                text(body, 14.5f, muted).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(12), 0, dp(12), 0)
                },
            )
        }
        if (bleState.isNotBlank() && !reconnecting &&
            bleState != "Desconectado" && !permissionNeeded
        ) {
            card.addView(
                text(bleState, 12f, muted).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, 0)
                },
            )
        }
        val connectLabel = if (focada && !permissionNeeded &&
            !reconnecting
        ) {
            "Conectar"
        } else {
            reconnectButtonLabel()
        }
        card.addView(
            bigButton(connectLabel, primary = true) {
                connectFlow()
            }.apply {
                isEnabled = !reconnecting
                if (focada) {
                    textSize = 17f
                    setPadding(dp(58), dp(17), dp(58), dp(17))
                }
            },
            LinearLayout.LayoutParams(
                if (focada) {
                    ViewGroup.LayoutParams.WRAP_CONTENT
                } else {
                    ViewGroup.LayoutParams.MATCH_PARENT
                },
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setMargins(0, dp(24), 0, 0)
            },
        )
        if (!focada) {
            card.addView(bigButton("Abrir a biblioteca", primary = false) {
                goTab("Biblioteca")
            })
        } else {
            // A biblioteca continua acessível sem o pedal, como
            // texto discreto, sem encher a tela focada.
            card.addView(
                text("Abrir a biblioteca", 14f, muted, bold = true)
                    .apply {
                        gravity = Gravity.CENTER
                        minimumHeight = dp(48)
                        setPadding(dp(16), dp(14), dp(16), dp(14))
                        contentDescription =
                            I18n.tr("Abrir a biblioteca")
                        setOnClickListener { goTab("Biblioteca") }
                    },
            )
        }
        return card
    }

    private fun paramRow(
        label: String,
        byteIndex: Int,
        valueLabel: (Int) -> String = { it.toString() },
    ): View {
        // Palco limpo: rótulo, controle e valor na mesma linha.
        // Focada: rótulo e valor em cima, controle inteiro
        // embaixo, como na prévia F.
        val row = LinearLayout(this).apply {
            orientation = if (focada) {
                LinearLayout.VERTICAL
            } else {
                LinearLayout.HORIZONTAL
            }
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        val labelView = text(
            label,
            14f,
            if (focada) muted else paper,
            bold = !focada,
        )
        presetBytes = PresetGuard.normalize(presetBytes)
        val value = text(
            valueLabel(presetBytes[byteIndex].coerceIn(0, 127)),
            14f, if (focada) paper else redSoft, bold = true,
        )
            .apply {
                gravity = Gravity.END
                isClickable = true
                setPadding(dp(6), dp(6), dp(2), dp(6))
                contentDescription = I18n.tr("Digitar valor de $label")
                setOnClickListener {
                    if (source != Source.MEMORIA && source != Source.DESCONECTADO) {
                        editValue(label, byteIndex, 0, 127) { it }
                    }
                }
            }
        val bar = SeekBar(this).apply {
            max = 127
            progress = presetBytes[byteIndex].coerceIn(0, 127)
            progressTintList = ColorStateList.valueOf(red)
            thumbTintList = ColorStateList.valueOf(red)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar?,
                    progress: Int,
                    fromUser: Boolean,
                ) {
                    if (!fromUser) return
                    try {
                        presetBytes = PresetGuard.normalize(presetBytes)
                        // Mix do Delay é seletor de tipo em zonas:
                        // detente tátil ao trocar de tipo, igual
                        // aos blocos Mod e Reverb.
                        if (byteIndex == 13 &&
                            PresetGuard.typedZone(progress) !=
                            PresetGuard.typedZone(presetBytes[byteIndex])
                        ) {
                            seekBar?.performHapticFeedback(
                                HapticFeedbackConstants.CLOCK_TICK,
                            )
                        }
                        presetBytes[byteIndex] = progress.coerceIn(0, 127)
                        value.text = I18n.tr(
                            valueLabel(progress.coerceIn(0, 127)),
                        )
                    } catch (e: Throwable) {
                        addDiagnostic(
                            "Erro ao ajustar $label: ${e.message}",
                        )
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {
                    try {
                        CrashCapture.breadcrumb(
                            "arrasto do parâmetro $label",
                        )
                        draggingControl = true
                        seekBar?.parent
                            ?.requestDisallowInterceptTouchEvent(true)
                    } catch (e: Throwable) {
                        draggingControl = false
                        addDiagnostic(
                            "Erro ao ajustar $label: ${e.message}",
                        )
                    }
                }

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    try {
                        CrashCapture.breadcrumb(
                            "soltar do parâmetro $label",
                        )
                        seekBar?.parent
                            ?.requestDisallowInterceptTouchEvent(false)
                        draggingControl = false
                        renderPending = false
                        sendLive(switchIndex = null)
                        postRender()
                    } catch (e: Throwable) {
                        draggingControl = false
                        try {
                            seekBar?.parent
                                ?.requestDisallowInterceptTouchEvent(false)
                        } catch (_: Throwable) {
                        }
                        addDiagnostic(
                            "Erro ao ajustar $label: ${e.message}",
                        )
                        safeToast(
                            "Não consegui ajustar $label: ${e.message}",
                        )
                        postRender()
                    }
                }
            })
        }
        if (focada) {
            val head = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(
                labelView,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ),
            )
            head.addView(value)
            row.addView(head)
            row.addView(
                bar,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        } else {
            row.addView(
                labelView,
                LinearLayout.LayoutParams(
                    dp(124),
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            row.addView(
                bar,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ),
            )
            row.addView(
                value,
                LinearLayout.LayoutParams(
                    dp(44),
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        return row
    }

    private fun chooseAmpCab() {
        val amps = ampNames.mapIndexed { i, nome -> "Amp ${i + 1}: $nome" }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Modelo do amp"))
            .setItems((amps.toTypedArray()).map { I18n.tr(it) }.toTypedArray()) { _, which ->
                presetBytes[5] = which
                presetBytes[0] = 1
                sendLive(switchIndex = null)
                render()
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun chooseCab() {
        val cabs = cabNames.mapIndexed { i, nome ->
            if (i == 0) "Cab desligado" else "Cab $i: $nome"
        }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Cab IR"))
            .setItems((cabs.toTypedArray()).map { I18n.tr(it) }.toTypedArray()) { _, which ->
                presetBytes[17] = which
                sendLive(switchIndex = null)
                render()
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun ledRow(): View {
        val colors = listOf(
            "Vermelho" to intArrayOf(255, 0, 0),
            "Verde" to intArrayOf(0, 255, 0),
            "Azul" to intArrayOf(0, 80, 255),
            "Âmbar" to intArrayOf(255, 160, 0),
            "Rosa" to intArrayOf(255, 0, 160),
            "Ciano" to intArrayOf(0, 220, 255),
            "Branco" to intArrayOf(255, 255, 255),
            "Roxo" to intArrayOf(150, 0, 255),
        )
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(
            text(
                "Cor do LED do preset",
                13f,
                paper,
                bold = true,
            ).apply { setPadding(dp(4), dp(8), dp(4), dp(4)) },
        )
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        for ((nome, rgb) in colors) {
            val selected = presetBytes[18] == rgb[0] &&
                presetBytes[19] == rgb[1] && presetBytes[20] == rgb[2]
            val swatch = text(if (selected) "●" else "○", 20f, Color.rgb(rgb[0], rgb[1], rgb[2]))
                .apply {
                    gravity = Gravity.CENTER
                    background = rounded(
                        blockBg,
                        12,
                        if (selected) red else altStroke,
                    )
                    setPadding(0, dp(6), 0, dp(6))
                    contentDescription = I18n.tr("LED $nome")
                    setOnClickListener {
                        presetBytes[18] = rgb[0]
                        presetBytes[19] = rgb[1]
                        presetBytes[20] = rgb[2]
                        if (source == Source.PEDAL && ble.ready && readingPedal) {
                            // Igual ao ajuste ao vivo: fica local
                            // e vai uma vez quando a leitura fechar.
                            pendingLedAfterRead = true
                        } else if (source == Source.PEDAL && ble.ready) {
                            ble.writeLed(bytesToByteArray(presetBytes)) { result ->
                                result.onFailure { e ->
                                    Toast.makeText(
                                        this@MainActivity,
                                        I18n.tr("Não consegui mudar o LED: ${e.message}"),
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            }
                        }
                        render()
                    }
                }
            row.addView(
                swatch,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { setMargins(dp(3), 0, dp(3), 0) },
            )
        }
        column.addView(row)
        return column
    }

    /**
     * Bypass na tela principal, conectado ou na demonstração,
     * nunca escondido dentro de parâmetros. Estado claro com
     * chave e texto ligado ou desligado, toque alterna com a
     * leitura de volta que já existia.
     */
    private fun bypassRow(): View? {
        val show = demo ||
            (source == Source.PEDAL && identity.isNotBlank())
        if (!show) return null
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(
                if (bypassOn) {
                    if (lightTheme) {
                        Color.argb(30, 224, 35, 46)
                    } else {
                        Color.argb(46, 224, 35, 46)
                    }
                } else {
                    pal.card
                },
                if (focada) 16 else 20,
                if (bypassOn) red else pal.line,
            )
            setPadding(dp(18), dp(6), dp(10), dp(6))
            minimumHeight = dp(56)
            contentDescription = I18n.tr(
                if (bypassOn) "Bypass: ligado" else "Bypass: desligado",
            )
            isClickable = true
            setOnClickListener { toggleBypass() }
        }
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        titles.addView(text("Bypass", 16f, paper, bold = true))
        titles.addView(
            text(
                if (bypassOn) {
                    "Ligado, som limpo sem efeitos"
                } else {
                    "Desligado, preset soando"
                },
                12.5f,
                muted,
            ),
        )
        row.addView(
            titles,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ),
        )
        row.addView(
            SwitchView(bypassOn, focadaSize = true).apply {
                contentDescription = I18n.tr(
                    if (bypassOn) {
                        "Bypass: ligado"
                    } else {
                        "Bypass: desligado"
                    },
                )
                setOnClickListener { toggleBypass() }
            },
            LinearLayout.LayoutParams(dp(64), dp(48)),
        )
        return row
    }

    private fun pedalSwitchesRow(): View? {
        if (source != Source.PEDAL || identity.isBlank()) return null
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        row.addView(
            smallButton(
                when (loopbackOn) {
                    true -> "Loopback: ligado"
                    false -> "Loopback: desligado"
                    null -> "Loopback: não lido"
                },
            ) { toggleLoopback() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { setMargins(dp(4), dp(6), dp(4), 0) },
        )
        return row
    }

    private fun toggleBypass() {
        if (demo) {
            bypassOn = !bypassOn
            Toast.makeText(
                this,
                I18n.tr(
                    if (bypassOn) {
                        "Bypass ligado. Som limpo, sem efeitos."
                    } else {
                        "Bypass desligado, preset ${slotLabel(slotIndex)} de volta."
                    },
                ),
                Toast.LENGTH_SHORT,
            ).show()
            render()
            return
        }
        if (!ble.ready || writingPedal || readingPedal) return
        if (!bypassOn && dirty()) {
            AlertDialog.Builder(this)
                .setTitle(I18n.tr("Ligar o bypass?"))
                .setMessage(
                    I18n.tr("O preset tem alterações ainda não gravadas. " +
                        "Ligar o bypass descarta essas alterações " +
                        "no pedal. Salve antes se quiser manter."),
                )
                .setPositiveButton(I18n.tr("Descartar e ligar")) { _, _ ->
                    doToggleBypass(true)
                }
                .setNegativeButton(I18n.tr("Voltar"), null)
                .showSafely()
            return
        }
        doToggleBypass(!bypassOn)
    }

    private fun doToggleBypass(on: Boolean) {
        writingPedal = true
        bleState = if (on) "Ligando o bypass" else "Saindo do bypass"
        render()
        ble.setBypass(slotIndex, on) { result ->
            writingPedal = false
            result.onSuccess { write ->
                bypassOn = on
                bleState = "Pedal conectado"
                if (!on) {
                    presetBytes = byteArrayToInts(write.currentPreset)
                    originalBytes = presetBytes.copyOf()
                    presetName = displayPresetName(slotIndex)
                    saveLastRead()
                }
                Toast.makeText(
                    this,
                    I18n.tr(if (on) {
                        "Bypass ligado. Som limpo, sem efeitos."
                    } else {
                        "Bypass desligado, preset ${slotLabel(slotIndex)} de volta."
                    }),
                    Toast.LENGTH_SHORT,
                ).show()
                render()
            }.onFailure { e ->
                bleState = "Pedal conectado"
                AlertDialog.Builder(this)
                    .setTitle(I18n.tr("O bypass não fechou"))
                    .setMessage(
                        I18n.tr("${e.message}\n\nO diagnóstico em Ajustes " +
                            "mostra até onde foi."),
                    )
                    .setPositiveButton(I18n.tr("Entendi"), null)
                    .showSafely()
                render()
            }
        }
    }

    private fun toggleLoopback() {
        if (!ble.ready || writingPedal || readingPedal) return
        val next = loopbackOn != true
        writingPedal = true
        render()
        ble.setLoopback(next) { result ->
            writingPedal = false
            result.onSuccess { now ->
                loopbackOn = now
                Toast.makeText(
                    this,
                    I18n.tr(if (now) {
                        "Loopback ligado: o áudio do celular ou do " +
                            "computador entra na gravação."
                    } else {
                        "Loopback desligado: a gravação leva só a guitarra."
                    }),
                    Toast.LENGTH_LONG,
                ).show()
                render()
            }.onFailure { e ->
                Toast.makeText(
                    this,
                    I18n.tr("Não consegui mudar o loopback: ${e.message}"),
                    Toast.LENGTH_LONG,
                ).show()
                render()
            }
        }
    }

    private fun paramsOpen(): Boolean =
        if (focada) paramsOpenFocada else paramsOpenPalco

    private fun setParamsOpen(open: Boolean) {
        if (focada) {
            paramsOpenFocada = open
            prefs.edit()
                .putBoolean("parametros_focada", open).apply()
        } else {
            paramsOpenPalco = open
            prefs.edit()
                .putBoolean("parametros_palco", open).apply()
        }
    }

    /**
     * Parâmetros completos retráteis nas duas interfaces, com
     * estado lembrado por interface. Título e seta abrem e
     * fecham com animação suave. Edição ao vivo e gravação pelo
     * caminho já provado, resto preservado byte a byte.
     */
    private fun parametersSection(includeExtras: Boolean): View {
        val open = paramsOpen()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (!focada) {
                background = rounded(pal.card, 20, pal.line)
                elevation = if (oled) 0f else dp(2).toFloat()
                setPadding(dp(18), dp(14), dp(18), dp(14))
            }
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (focada) Gravity.CENTER else Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            contentDescription = I18n.tr("Parâmetros completos")
            isClickable = true
        }
        val arrow: TextView
        if (focada) {
            head.addView(
                text("Parâmetros", 15f, muted, bold = true),
            )
            arrow = text(if (open) "▴" else "▾", 13f, muted).apply {
                setPadding(dp(8), 0, 0, 0)
            }
            head.addView(arrow)
        } else {
            val titles = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            titles.addView(
                text("Parâmetros completos", 16.5f, paper, bold = true),
            )
            titles.addView(
                text("Ganho, EQ e mixes do preset", 12.5f, muted)
                    .apply { setPadding(0, dp(2), 0, 0) },
            )
            head.addView(
                titles,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ),
            )
            arrow = text(if (open) "▴" else "▾", 16f, muted).apply {
                gravity = Gravity.CENTER
                background = rounded(pal.card, 10, pal.line)
                minWidth = dp(48)
                minHeight = dp(48)
                setPadding(dp(12), dp(12), dp(12), dp(12))
            }
            head.addView(arrow)
        }
        column.addView(head)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (open) View.VISIBLE else View.GONE
        }
        val chooseRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        chooseRow.addView(
            smallButton(
                "Amp ${presetBytes[5] + 1}: " +
                    ampNames.getOrElse(presetBytes[5]) { "" },
            ) { chooseAmpCab() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { setMargins(dp(4), dp(6), dp(4), dp(6)) },
        )
        chooseRow.addView(
            smallButton(
                if (presetBytes[17] == 0) {
                    "Cab: desligado"
                } else {
                    "Cab ${presetBytes[17]}: " +
                        cabNames.getOrElse(presetBytes[17]) { "" }
                },
            ) { chooseCab() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { setMargins(dp(4), dp(6), dp(4), dp(6)) },
        )
        body.addView(chooseRow)
        body.addView(paramRow("Ganho", 6))
        body.addView(paramRow("Agudo", 7))
        body.addView(paramRow("Médio", 8))
        body.addView(paramRow("Grave", 9))
        body.addView(paramRow("Volume", 10))
        body.addView(paramRow("Velocidade do Mod", 12))
        body.addView(
            paramRow("Mix do Delay", 13) { raw ->
                val names = listOf("analog", "tape", "dual")
                val zone = PresetGuard.typedZone(raw)
                "${names[zone]} ${PresetGuard.typedPosition(raw) + 1}"
            },
        )
        body.addView(paramRow("Mix do Reverb", 16))
        if (includeExtras) {
            body.addView(ledRow())
            pedalSwitchesRow()?.let { body.addView(it) }
        }
        body.addView(
            text(
                "Nomes de amp e cab do manual do firmware 96, " +
                    "conferência ouvindo no pedal pendente. " +
                    "Arraste e solte para ouvir na hora, salvar " +
                    "grava no slot com backup antes.",
                11f,
                muted,
            ).apply { setPadding(dp(4), dp(8), dp(4), 0) },
        )
        column.addView(body)
        head.setOnClickListener {
            val next = !paramsOpen()
            setParamsOpen(next)
            if (next) {
                body.visibility = View.VISIBLE
                body.alpha = 0f
                body.translationY = -dp(8).toFloat()
                body.animate().alpha(1f).translationY(0f)
                    .setDuration(380).start()
            } else {
                body.animate().alpha(0f)
                    .setDuration(220)
                    .withEndAction {
                        body.visibility = View.GONE
                        body.alpha = 1f
                    }
                    .start()
            }
            // Seta acompanha no lugar. Nada de redesenhar a tela:
            // render() criava ScrollView novo no topo e parecia
            // reiniciar a tela ao abrir ou fechar parâmetros.
            arrow.text = if (next) "▴" else "▾"
        }
        return column
    }

    /** Chips de LED e loopback do Palco limpo. Bypass fica na tela principal. */
    private fun extrasChips(): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(ledRow())
        pedalSwitchesRow()?.let { column.addView(it) }
        return column
    }

    private fun disconnectPedal() {
        if (!::ble.isInitialized) return
        ble.disconnect()
        identity = ""
        reconnecting = false
        dropRetryUsed = true
        if (!loadLastRead()) {
            source = Source.DESCONECTADO
        } else {
            source = Source.MEMORIA
        }
        bleState = "Desconectado"
        if (tab != "Pedal") {
            val history = NavigationLogic.push(
                tabHistory, tab, "Pedal", connected = false,
            )
            tabHistory.clear()
            tabHistory.addAll(history)
            tab = "Pedal"
        } else {
            val clean = NavigationLogic.sanitizeHistory(
                tabHistory, connected = false,
            )
            tabHistory.clear()
            tabHistory.addAll(clean)
        }
        animateNextRender = true
        render()
    }

    private fun sectionTitle(label: String): View =
        text(label, 13f, pal.faint, bold = true, spacing = 0.16f)
            .apply { setPadding(dp(2), dp(28), dp(2), dp(12)) }

    /**
     * Interface Focada conectada: preset, cadeia em linha, um
     * bloco em foco com botão grande, parâmetros retráteis e
     * Salvar e Desfazer só quando há alteração. Sem alteração
     * são 19 elementos contando topo e barra, como na prévia F.
     */
    private fun focusedPedal(column: LinearLayout) {
        val blocks = blocks()
        focusBlock = focusBlock.coerceIn(0, blocks.lastIndex)
        val block = blocks[focusBlock]
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (wide()) {
                Gravity.START
            } else {
                Gravity.CENTER_HORIZONTAL
            }
        }
        left.addView(
            text(
                presetName,
                if (wide()) 42f else 34f,
                paper,
                bold = true,
            ).apply {
                gravity = if (wide()) Gravity.START else Gravity.CENTER
                setPadding(0, dp(24), 0, 0)
            },
        )
        left.addView(
            text(
                "BANCO ${slotLabel(slotIndex)}",
                14f,
                pal.faint,
                bold = true,
                spacing = 0.14f,
            ).apply {
                gravity = if (wide()) Gravity.START else Gravity.CENTER
                setPadding(0, dp(8), 0, 0)
            },
        )
        // Cadeia em linha: LED e nome, foco em vermelho.
        val chain = LinearLayout(this).apply {
            orientation = if (wide()) {
                LinearLayout.VERTICAL
            } else {
                LinearLayout.HORIZONTAL
            }
            setPadding(0, dp(36), 0, 0)
        }
        for ((index, item) in blocks.withIndex()) {
            val isOn = blockOn(item)
            val isFocus = index == focusBlock
            val cell = LinearLayout(this).apply {
                orientation = if (wide()) {
                    LinearLayout.HORIZONTAL
                } else {
                    LinearLayout.VERTICAL
                }
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                setPadding(dp(4), dp(8), dp(4), dp(8))
                contentDescription = I18n.tr(blockToggleLabel(item))
                isSelected = isFocus
                setOnClickListener {
                    // Toque simples foca o bloco. Toque duplo no
                    // mesmo ícone liga e desliga a modificação,
                    // sem precisar da chave.
                    val now = android.os.SystemClock.uptimeMillis()
                    if (blockDoubleTap.tap(item.byteIndex, now) &&
                        source != Source.MEMORIA &&
                        source != Source.DESCONECTADO
                    ) {
                        focusBlock = index
                        toggleBlock(item)
                    } else {
                        focusBlock = index
                        prefs
                            .edit().putLong("bloco_foco", index.toLong())
                            .apply()
                        render()
                    }
                }
            }
            cell.addView(
                View(this).apply {
                    background = rounded(
                        if (isOn) red else Color.TRANSPARENT,
                        999,
                        if (isOn) null else pal.faint,
                    )
                },
                LinearLayout.LayoutParams(
                    dp(if (isFocus) 12 else 8),
                    dp(if (isFocus) 12 else 8),
                ).apply {
                    gravity = Gravity.CENTER
                    if (wide()) setMargins(0, 0, dp(12), 0)
                    else setMargins(0, 0, 0, dp(9))
                },
            )
            cell.addView(
                text(
                    item.title.replace(" IR", ""),
                    if (wide()) 16f else 12.5f,
                    when {
                        isFocus -> redSoft
                        isOn -> paper
                        else -> pal.faint
                    },
                    bold = true,
                ).apply { gravity = Gravity.CENTER },
            )
            chain.addView(
                cell,
                if (wide()) {
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                } else {
                    LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f,
                    )
                },
            )
        }
        left.addView(chain)
        if (source == Source.MEMORIA) {
            left.addView(
                text(
                    "Último preset lido, é memória e não o estado " +
                        "atual. Conecte para editar de verdade.",
                    13.5f,
                    muted,
                ).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(18), dp(8), 0)
                },
            )
            column.addView(left)
            column.addView(
                memoryActions(vertical = true),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(20), 0, 0) },
            )
            return
        }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(36), 0, 0)
        }
        val focusHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        focusHead.addView(
            text(
                when (block.title) {
                    "GATE" -> "Gate"
                    "AMP" -> "Amp"
                    "CAB IR" -> "Cab IR"
                    "MOD" -> "Mod"
                    "DELAY" -> "Delay"
                    else -> "Reverb"
                },
                24f,
                paper,
                bold = true,
            ),
        )
        if (block.switchIndex != null) {
            val switchIndex = block.switchIndex
            val isOn =
                PresetGuard.normalize(presetBytes)[switchIndex] != 0
            focusHead.addView(
                SwitchView(isOn, focadaSize = true).apply {
                    contentDescription = I18n.tr(
                        "${block.title} " +
                            if (isOn) "ligado" else "desligado",
                    )
                    setOnClickListener {
                        presetBytes = PresetGuard.normalize(presetBytes)
                        presetBytes[switchIndex] =
                            if (presetBytes[switchIndex] == 0) 1 else 0
                        sendLive(switchIndex = switchIndex)
                        postRender()
                    }
                },
                LinearLayout.LayoutParams(dp(64), dp(48)).apply {
                    setMargins(dp(16), 0, 0, 0)
                },
            )
        } else {
            focusHead.addView(
                text(block.label, 15f, muted).apply {
                    setPadding(dp(14), 0, 0, 0)
                },
            )
        }
        right.addView(focusHead)
        val knobSize = if (wide()) 238 else 196
        val knob = KnobView(
            block.fraction,
            knobSize,
            detents = if (isDiscrete(block)) block.max + 1 else 0,
        )
        val isOff = !blockOn(block)
        val knobWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = if (isOff) 0.32f else 1f
            setPadding(0, dp(28), 0, 0)
        }
        knobWrap.addView(knob)
        val valueView = text(
            if (block.byteIndex == 5) {
                "${PresetGuard.normalize(presetBytes)[5] + 1}"
            } else {
                "${PresetGuard.normalize(presetBytes)[block.byteIndex]}"
            },
            30f,
            paper,
            bold = true,
        ).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            contentDescription = I18n.tr("Digitar valor de ${block.title}")
            setOnClickListener {
                if (block.byteIndex == 5) {
                    editValue(block.title, block.byteIndex, 1, 9) { it - 1 }
                } else {
                    editValue(block.title, block.byteIndex, 0, block.max) { it }
                }
            }
        }
        val valueRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        valueRow.addView(stepButton("−", "Diminuir ${block.title}") {
            stepBlock(block, -1)
        })
        valueRow.addView(valueView)
        valueRow.addView(stepButton("+", "Aumentar ${block.title}") {
            stepBlock(block, 1)
        })
        knobWrap.addView(valueRow)
        attachBlockTouch(knobWrap, knob, valueView, block)
        right.addView(knobWrap)
        bypassRow()?.let { row ->
            right.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(26), 0, 0) },
            )
        }
        right.addView(
            parametersSection(includeExtras = true),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(26), 0, 0) },
        )
        if (dirty()) {
            val saveRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            saveRow.addView(
                bigButton("Desfazer", primary = false) { undoEdits() },
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply { setMargins(0, 0, dp(6), 0) },
            )
            saveRow.addView(
                bigButton(
                    if (writingPedal) "Gravando..." else "Salvar no pedal",
                    primary = true,
                ) { saveFlow() }.apply { isEnabled = !writingPedal },
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1.4f,
                ).apply { setMargins(dp(6), 0, 0, 0) },
            )
            right.addView(
                saveRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(30), 0, 0) },
            )
        }
        if (wide()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(
                left,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply { setMargins(0, 0, dp(24), 0) },
            )
            row.addView(
                right,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1.25f,
                ).apply { setMargins(dp(24), 0, 0, 0) },
            )
            column.addView(row)
        } else {
            column.addView(left)
            column.addView(right)
        }
    }

    /**
     * Gesto do botão grande da Focada, mesmo caminho provado dos
     * blocos: trava a rolagem, ajuste fino afastando para o lado,
     * redesenho só ao soltar e envio ao vivo uma vez.
     */
    private fun attachBlockTouch(
        target: View,
        knob: KnobView,
        valueView: TextView,
        block: Block,
    ) {
        var startX = 0f
        var startY = 0f
        var startValue = 0
        var moved = false
        var gesture: KnobGesture? = null
        var lastZone = PresetGuard.typedZone(
            PresetGuard.normalize(presetBytes)[block.byteIndex],
        )
        target.setOnTouchListener { v, event ->
            try {
                presetBytes = PresetGuard.normalize(presetBytes)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        CrashCapture.breadcrumb(
                            "arrasto do bloco ${block.title}",
                        )
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        draggingControl = true
                        startX = event.x
                        startY = event.y
                        startValue = presetBytes[block.byteIndex]
                            .coerceIn(0, block.max)
                        moved = false
                        gesture = knobGestureFor(block, startX, startY)
                        lastZone = PresetGuard.typedZone(startValue)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (kotlin.math.abs(event.x - startX) > dp(12) ||
                            kotlin.math.abs(event.y - startY) > dp(12)
                        ) {
                            moved = true
                        }
                        val g = gesture ?: knobGestureFor(
                            block, startX, startY,
                        ).also { gesture = it }
                        val next = g.onMove(event.x, event.y)
                        if (next != startValue) moved = true
                        if (g.lastSteps != 0 &&
                            (isDiscrete(block) ||
                                (isTyped(block) &&
                                    PresetGuard.typedZone(next) != lastZone))
                        ) {
                            detentTick(v, knob)
                        }
                        lastZone = PresetGuard.typedZone(next)
                        if (next != presetBytes[block.byteIndex]) {
                            presetBytes[block.byteIndex] = next
                            knob.fraction = if (block.max == 0) {
                                0f
                            } else {
                                next / block.max.toFloat()
                            }
                            knob.invalidate()
                            valueView.text = if (block.byteIndex == 5) {
                                "${next + 1}"
                            } else {
                                "$next"
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        CrashCapture.breadcrumb(
                            "soltar do bloco ${block.title}",
                        )
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        draggingControl = false
                        if (moved &&
                            presetBytes[block.byteIndex] != startValue
                        ) {
                            if (block.byteIndex == 5) presetBytes[0] = 1
                            if (block.byteIndex == 4 &&
                                presetBytes[4] != 0
                            ) {
                                lastGateValue = presetBytes[4]
                            }
                            if (block.byteIndex == 17 &&
                                presetBytes[17] != 0
                            ) {
                                lastCabValue = presetBytes[17]
                            }
                            sendLive(switchIndex = null)
                        }
                        if (moved) {
                            blockDoubleTap.reset()
                        } else if (
                            event.actionMasked == MotionEvent.ACTION_UP &&
                            blockDoubleTap.tap(
                                block.byteIndex,
                                event.eventTime,
                            )
                        ) {
                            // Toque duplo na rodinha também liga e
                            // desliga, igual ao ícone da cadeia.
                            toggleBlock(block)
                        }
                        v.performClick()
                        renderPending = false
                        postRender()
                        true
                    }
                    else -> false
                }
            } catch (e: Throwable) {
                draggingControl = false
                try {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                } catch (_: Throwable) {
                }
                try {
                    addDiagnostic(
                        "Erro ao ajustar ${block.title}: ${e.message}",
                    )
                } catch (_: Throwable) {
                }
                safeToast(
                    "Não consegui ajustar ${block.title}: ${e.message}",
                )
                postRender()
                true
            }
        }
    }

    private fun pedalTab(column: LinearLayout) {
        if (source == Source.DESCONECTADO) {
            column.addView(
                disconnectedCard(),
                LinearLayout.LayoutParams(
                    if (wide()) dp(560) else ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setMargins(0, dp(22), 0, 0)
                },
            )
            return
        }
        if (focada) {
            focusedPedal(column)
            return
        }
        // Palco limpo: cartão do preset, cadeia em grade,
        // parâmetros retráteis, chips e ações grandes.
        if (wide()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            left.addView(presetCard())
            bypassRow()?.let { row ->
                left.addView(
                    row,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { setMargins(0, dp(14), 0, 0) },
                )
            }
            left.addView(sectionTitle("Cadeia de efeitos"))
            left.addView(chainGrid())
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            if (source == Source.MEMORIA) {
                right.addView(
                    text("Sem conexão", 18f, paper, bold = true).apply {
                        setPadding(dp(4), dp(2), 0, dp(10))
                    },
                )
                right.addView(
                    text(
                        "A grade dos 36 presets e o salvar no pedal voltam quando o Tank-G v2 conectar e a leitura fechar.",
                        13f,
                        muted,
                    ).apply { setPadding(dp(4), 0, dp(4), dp(10)) },
                )
                right.addView(memoryActions(vertical = true))
            } else {
                right.addView(parametersSection(includeExtras = false))
                right.addView(
                    extrasChips(),
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { setMargins(0, dp(16), 0, 0) },
                )
                right.addView(
                    bigButton(
                        if (writingPedal) {
                            "Gravando..."
                        } else {
                            "Salvar no pedal"
                        },
                        primary = true,
                    ) { saveFlow() }.apply {
                        isEnabled = !writingPedal
                    },
                )
                if (source == Source.PEDAL) {
                    right.addView(
                        bigButton("Desconectar", primary = false) {
                            disconnectPedal()
                        },
                    )
                }
            }
            row.addView(
                left,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply { setMargins(0, 0, dp(14), 0) },
            )
            row.addView(
                right,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply { setMargins(dp(14), 0, 0, 0) },
            )
            column.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(10), 0, 0) },
            )
            return
        }
        column.addView(
            presetCard(),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(6), 0, 0) },
        )
        bypassRow()?.let { row ->
            column.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(14), 0, 0) },
            )
        }
        column.addView(sectionTitle("Cadeia de efeitos"))
        column.addView(chainGrid())
        if (source == Source.MEMORIA) {
            column.addView(
                memoryActions(vertical = false),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(18), 0, 0) },
            )
            return
        }
        column.addView(sectionTitle("Parâmetros completos"))
        column.addView(parametersSection(includeExtras = false))
        column.addView(
            extrasChips(),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(16), 0, 0) },
        )
        column.addView(
            bigButton(
                if (writingPedal) "Gravando..." else "Salvar no pedal",
                primary = true,
            ) { saveFlow() }.apply { isEnabled = !writingPedal },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(14), 0, 0) },
        )
        if (source == Source.PEDAL) {
            column.addView(
                bigButton("Desconectar", primary = false) {
                    disconnectPedal()
                },
            )
        }
    }

    /**
     * Tocar num preset da grade: conectado, troca de verdade no
     * pedal e relê o preset atual. Alteração não gravada pede
     * confirmação antes de descartar. Sem conexão, abre local
     * só na demonstração, sem fingir que o pedal trocou.
     */
    private fun selectSlot(i: Int, goPedal: Boolean = false) {
        CrashCapture.breadcrumb("trocar de preset início")
        if (demo) {
            slotIndex = i
            presetName = if (i == 6) {
                "Limpo de demonstração"
            } else {
                "Preset %s de demonstração".format(slotLabel(i))
            }
            originalBytes = presetBytes.copyOf()
            render()
            if (goPedal) goTab("Pedal")
            return
        }
        if (!ble.ready || identity.isBlank()) {
            Toast.makeText(
                this,
                I18n.tr("Reconecte no pedal para trocar de preset nele."),
                Toast.LENGTH_LONG,
            ).show()
            connectFlow()
            return
        }
        if (i == slotIndex && !dirty()) {
            if (goPedal) goTab("Pedal")
            return
        }
        if (dirty()) {
            AlertDialog.Builder(this)
                .setTitle(I18n.tr("Descartar alterações?"))
                .setMessage(
                    I18n.tr("O preset ${slotLabel(slotIndex)} tem alterações " +
                        "ainda não gravadas. Trocar para " +
                        "${slotLabel(i)} descarta essas alterações " +
                        "no pedal e na tela."),
                )
                .setPositiveButton(I18n.tr("Descartar e trocar")) { _, _ ->
                    doSelectSlot(i, goPedal)
                }
                .setNegativeButton(I18n.tr("Voltar"), null)
                .showSafely()
            return
        }
        doSelectSlot(i, goPedal)
    }

    private fun doSelectSlot(i: Int, goPedal: Boolean) {
        if (writingPedal || readingPedal) return
        CrashCapture.breadcrumb("troca de preset no pedal início")
        writingPedal = true
        bleState = "Trocando de preset"
        render()
        ble.selectPreset(i) { result ->
            writingPedal = false
            result.onSuccess { write ->
                CrashCapture.breadcrumb("troca de preset pronta")
                bypassOn = false
                slotIndex = i
                presetBytes = byteArrayToInts(write.currentPreset)
                originalBytes = presetBytes.copyOf()
                presetName = displayPresetName(i)
                source = Source.PEDAL
                bleState = "Pedal conectado"
                saveLastRead()
                Toast.makeText(
                    this,
                    I18n.tr("Preset ${slotLabel(i)} carregado no pedal."),
                    Toast.LENGTH_SHORT,
                ).show()
                if (goPedal) goTab("Pedal") else render()
            }.onFailure { e ->
                CrashCapture.breadcrumb("troca de preset falhou")
                bleState = "Pedal conectado"
                AlertDialog.Builder(this)
                    .setTitle(I18n.tr("Não consegui trocar de preset"))
                    .setMessage(
                        I18n.tr("${e.message}\n\nNada foi gravado. O diagnóstico " +
                            "em Ajustes mostra até onde foi."),
                    )
                    .setPositiveButton(I18n.tr("Entendi"), null)
                    .showSafely()
                render()
            }
        }
    }

    /** Os 36 lidos completos são a base do backup antes de gravar. */
    private fun fullBank(): List<IntArray>? {
        val bank = bankPresets ?: return null
        if (bank.size != 36 || bank.any { it == null }) return null
        return bank.map { it!! }
    }

    private fun canWriteNow(): Boolean {
        if (!ble.ready || identity.isBlank()) {
            Toast.makeText(
                this,
                I18n.tr("Conecte no pedal antes de gravar. O botão Reconectar " +
                    "fica na tela Pedal e a leitura acontece sozinha."),
                Toast.LENGTH_LONG,
            ).show()
            return false
        }
        if (fullBank() == null) {
            Toast.makeText(
                this,
                I18n.tr("Antes de gravar o Tonka precisa dos 36 presets " +
                    "lidos para o backup. Reconecte ou releia no " +
                    "diagnóstico de Ajustes."),
                Toast.LENGTH_LONG,
            ).show()
            return false
        }
        if (writingPedal || readingPedal) return false
        return true
    }

    private fun backupItems(): JSONArray {
        val raw = prefs
            .safeString("backups36", "[]") ?: "[]"
        return try {
            JSONArray(raw).sanitizedObjects(
                maxItems = 20,
                requiredStringField = "bank_hex",
            )
        } catch (_: Exception) {
            JSONArray()
        }
    }

    /** Backups para desenhar: sem reanalisar a cada redesenho. */
    private fun backupItemsCached(): JSONArray {
        val raw = prefs.safeString("backups36", "[]") ?: "[]"
        val cached = cachedBackups
        if (cached != null && cachedBackupsRaw == raw) return cached
        val parsed = backupItems()
        cachedBackupsRaw = raw
        cachedBackups = parsed
        return parsed
    }

    /**
     * Backup automático dos 36 antes de qualquer escrita, com
     * data, guardado na biblioteca e em arquivo interno. Se não
     * der para guardar, a escrita não começa.
     */
    private fun createBackup(reason: String): Boolean {
        val bank = fullBank() ?: return false
        val pieces = JSONArray()
        bank.forEach { preset ->
            pieces.put(preset.joinToString("") { "%02x".format(it) })
        }
        val assembled = RustCore.command(
            JSONObject().put("cmd", "assemble_bank")
                .put("header_hex", "a55a")
                .put("presets_hex", pieces),
        )
        if (!assembled.optBoolean("ok")) return false
        val bankHex = assembled.getString("bank_hex")
        val now = System.currentTimeMillis()
        val whenText = SimpleDateFormat(
            I18n.dateTimePattern(withSeconds = true),
            I18n.locale(),
        ).format(Date(now))
        val item = JSONObject()
            .put("nome", "Backup $whenText, $reason")
            .put("quando", now)
            .put("bank_hex", bankHex)
        val items = backupItems()
        val kept = JSONArray()
        kept.put(item)
        for (i in 0 until minOf(items.length(), 19)) {
            kept.put(items.getJSONObject(i))
        }
        val saved = prefs.edit()
            .putString("backups36", kept.toString())
            .commit()
        if (!saved) return false
        cachedBackupsRaw = null
        cachedBackups = null
        try {
            val dir = File(filesDir, "backups").apply { mkdirs() }
            File(dir, "backup-$now.hex").writeText(bankHex)
        } catch (_: Exception) {
            // A cópia da biblioteca já está guardada e é a que a
            // restauração usa. O arquivo interno é reforço.
        }
        addDiagnostic("Backup dos 36 guardado na biblioteca.")
        return true
    }

    private fun chooseSlotDialog(title: String, action: (Int) -> Unit) {
        val labels = Array(36) { slotLabel(it) }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr(title))
            .setItems((labels).map { I18n.tr(it) }.toTypedArray()) { _, which -> action(which) }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    /** Salvar o preset da tela, no slot atual ou em outro. */
    private fun saveFlow() {
        CrashCapture.breadcrumb("salvar início")
        when (source) {
            Source.DEMO -> {
                AlertDialog.Builder(this)
                    .setTitle(I18n.tr("Demonstração não grava"))
                    .setMessage(
                        I18n.tr("Este preset é só demonstração e não veio do " +
                            "seu pedal. Conecte no Tank-G v2 para editar " +
                            "e gravar de verdade."),
                    )
                    .setPositiveButton(I18n.tr("Entendi"), null)
                    .showSafely()
                return
            }
            Source.MEMORIA, Source.DESCONECTADO -> {
                connectFlow()
                return
            }
            else -> Unit
        }
        if (!canWriteNow()) return
        val bytes = presetBytes.copyOf()
        val nome = presetName
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Salvar no pedal"))
            .setMessage(
                I18n.tr(if (dirty()) {
                    "Gravar as alterações no preset ${slotLabel(slotIndex)} " +
                        "ou escolher outro slot? Antes de gravar, o " +
                        "Tonka guarda um backup dos 36 presets na " +
                        "biblioteca e depois confere a gravação lendo " +
                        "de volta, byte a byte."
                } else {
                    "Sem alterações na tela. Gravar mesmo assim no " +
                        "preset ${slotLabel(slotIndex)}, igual ao que " +
                        "já está lá, ou escolher outro slot? Antes de " +
                        "gravar, o Tonka guarda um backup dos 36 " +
                        "presets na biblioteca e depois confere lendo " +
                        "de volta, byte a byte."
                }),
            )
            .setPositiveButton(I18n.tr("Salvar em ${slotLabel(slotIndex)}")) { _, _ ->
                confirmSave(slotIndex, bytes, nome)
            }
            .setNeutralButton(I18n.tr("Escolher outro slot")) { _, _ ->
                chooseSlotDialog("Gravar em qual preset?") { slot ->
                    confirmSave(slot, bytes, nome)
                }
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun confirmSave(slot: Int, bytes: IntArray, nome: String) {
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Gravar em ${slotLabel(slot)}?"))
            .setMessage(
                I18n.tr("Isso substitui o preset ${slotLabel(slot)} do pedal " +
                    "por \"$nome\". Um backup dos 36 presets de agora " +
                    "fica guardado na biblioteca antes, com data, " +
                    "para restaurar quando quiser."),
            )
            .setPositiveButton(I18n.tr("Gravar")) { _, _ -> doSave(slot, bytes) }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun doSave(slot: Int, bytes: IntArray) {
        if (!canWriteNow()) return
        if (!createBackup("antes de gravar em ${slotLabel(slot)}")) {
            AlertDialog.Builder(this)
                .setTitle(I18n.tr("Backup não guardado"))
                .setMessage(
                    I18n.tr("Não consegui guardar o backup dos 36 presets " +
                        "neste aparelho, então nada foi gravado no pedal."),
                )
                .setPositiveButton(I18n.tr("Entendi"), null)
                .showSafely()
            return
        }
        val originalSlot = fullBank()?.get(slot)?.let { bytesToByteArray(it) }
        CrashCapture.breadcrumb("gravação início")
        writingPedal = true
        bleState = "Gravando no pedal"
        render()
        ble.savePreset(slot, bytesToByteArray(bytes), originalSlot) { result ->
            writingPedal = false
            result.onSuccess { write ->
                CrashCapture.breadcrumb("gravação pronta")
                val bank = bankPresets?.toMutableList()
                if (bank != null && slot in bank.indices) {
                    bank[slot] = bytes.copyOf()
                    bankPresets = bank
                }
                slotIndex = slot
                presetBytes = byteArrayToInts(write.currentPreset)
                originalBytes = presetBytes.copyOf()
                presetName = displayPresetName(slot)
                source = Source.PEDAL
                bleState = "Pedal conectado"
                markWrite()
                saveLastRead()
                AlertDialog.Builder(this)
                    .setTitle(I18n.tr("Gravado em ${slotLabel(slot)}"))
                    .setMessage(
                        I18n.tr("O pedal confirmou, a leitura de volta bateu " +
                            "byte a byte e o preset ${slotLabel(slot)} " +
                            "está carregado. O backup de antes da " +
                            "gravação ficou na biblioteca."),
                    )
                    .setPositiveButton(I18n.tr("Beleza"), null)
                    .showSafely()
                render()
            }.onFailure { e ->
                CrashCapture.breadcrumb("gravação falhou")
                bleState = "Pedal conectado"
                AlertDialog.Builder(this)
                    .setTitle(I18n.tr("A gravação não fechou"))
                    .setMessage(
                        I18n.tr("${e.message}\n\nO backup dos 36 de antes da " +
                            "tentativa continua guardado na biblioteca. " +
                            "O diagnóstico em Ajustes mostra até onde foi."),
                    )
                    .setPositiveButton(I18n.tr("Entendi"), null)
                    .showSafely()
                render()
            }
        }
    }

    /** Gravar um preset da biblioteca num slot do pedal. */
    private fun saveLibraryItemToPedal(nome: String, bytes: IntArray) {
        if (!canWriteNow()) return
        chooseSlotDialog("Gravar \"$nome\" em qual preset?") { slot ->
            confirmSave(slot, bytes.copyOf(), nome)
        }
    }

    /**
     * Restaurar os 36 de um backup ou arquivo importado, um
     * preset por vez, com backup do estado atual antes.
     */
    private fun restoreBankFlow(nome: String, presets: List<IntArray>) {
        if (!canWriteNow()) return
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Restaurar os 36 presets?"))
            .setMessage(
                I18n.tr("\"$nome\" substitui todos os 36 presets do pedal, " +
                    "um por vez, com leitura de volta de cada um. " +
                    "Antes, o estado atual também vira um backup " +
                    "na biblioteca, com data."),
            )
            .setPositiveButton(I18n.tr("Restaurar")) { _, _ ->
                if (!createBackup("antes de restaurar os 36")) {
                    Toast.makeText(
                        this,
                        I18n.tr("Não consegui guardar o backup atual. Nada foi gravado."),
                        Toast.LENGTH_LONG,
                    ).show()
                    return@setPositiveButton
                }
                writingPedal = true
                bleState = "Gravando os 36 presets"
                render()
                ble.writeBank(
                    presets.map { bytesToByteArray(it) },
                    fullBank()?.map { bytesToByteArray(it) },
                    slotIndex,
                ) { result ->
                    writingPedal = false
                    result.onSuccess { write ->
                        bankPresets = write.storedPresets?.map {
                            byteArrayToInts(it)
                        } ?: presets
                        presetBytes = byteArrayToInts(write.currentPreset)
                        originalBytes = presetBytes.copyOf()
                        presetName = displayPresetName(slotIndex)
                        source = Source.PEDAL
                        bleState = "Pedal conectado"
                        markWrite()
                        saveLastRead()
                        AlertDialog.Builder(this)
                            .setTitle(I18n.tr("36 presets restaurados"))
                            .setMessage(
                                I18n.tr("Cada preset foi gravado e lido de " +
                                    "volta, e a conferência final dos " +
                                    "36 bateu byte a byte."),
                            )
                            .setPositiveButton(I18n.tr("Beleza"), null)
                            .showSafely()
                        goTab("Pedal")
                    }.onFailure { e ->
                        bleState = "Pedal conectado"
                        AlertDialog.Builder(this)
                            .setTitle(I18n.tr("A restauração não fechou"))
                            .setMessage(
                                I18n.tr("${e.message}\n\nO backup do estado de " +
                                    "antes da tentativa continua na " +
                                    "biblioteca para restaurar."),
                            )
                            .setPositiveButton(I18n.tr("Entendi"), null)
                            .showSafely()
                        render()
                    }
                }
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    /** Presets de uma imagem de 758 bytes, validados no núcleo. */
    private fun presetsFromBankHex(bankHex: String): List<IntArray>? {
        if (bankHex.length != 1516) return null
        val out = RustCore.command(
            JSONObject().put("cmd", "decode_bank").put("hex", bankHex),
        )
        if (!out.optBoolean("ok")) return null
        val arr = out.optJSONArray("presets") ?: return null
        if (arr.length() != 36) return null
        return List(arr.length()) { i ->
            jsonBytes(arr.getJSONObject(i).getJSONArray("bytes"))
        }
    }

    private fun presetsTab(column: LinearLayout) {
        column.addView(text("Presets", if (wide()) 32f else 24f, paper, bold = true).apply {
            setPadding(0, dp(18), 0, dp(6))
        })
        column.addView(
            text(
                when {
                    bankPresets != null && bankPresets!!.all { it != null } ->
                        "Os 36 presets lidos do pedal. Toque para " +
                            "trocar nele de verdade. Segure um preset " +
                            "para trocar de lugar, copiar, renomear " +
                            "neste aparelho ou exportar .tkg."
                    bankPresets != null ->
                        "Leitura parcial: ${bankPresets!!.count { it != null }} de 36 " +
                            "presets lidos do pedal. Os apagados não responderam. " +
                            "Reconecte para ler de novo antes de gravar."
                    demo ->
                        "Grade de demonstração dos 36 presets. Não veio do seu pedal."
                    else ->
                        "Os 36 presets aparecem aqui depois de conectar no Tank-G v2. Reconecte na aba Pedal e a leitura acontece sozinha."
                },
                13f,
                muted,
            ).apply { setPadding(0, 0, 0, dp(12)) },
        )
        val grid = GridLayout(this).apply {
            columnCount = when {
                veryWide() -> 9
                wide() -> 6
                else -> 4
            }
        }
        for (i in 0 until 36) {
            val on = i == slotIndex && (bankPresets != null || demo)
            val bankLetter = 'A' + (i % 4)
            val missing = bankPresets != null && bankPresets!![i] == null
            val localName = localNames[i]
            val slot = text(
                "%d%s".format(i / 4 + 1, bankLetter) +
                    if (localName != null) "\n$localName" else "",
                if (wide()) 17f else 14f,
                if (on) Color.WHITE else if (missing) muted else paper,
                bold = true,
            ).apply {
                gravity = Gravity.CENTER
                background = rounded(if (on) red else pal.card, 18, if (on) null else pal.line)
                setPadding(0, if (wide()) dp(18) else dp(12), 0, if (wide()) dp(18) else dp(12))
                alpha = if (missing) 0.45f else 1f
                setOnLongClickListener {
                    if (!missing && bankPresets != null) {
                        presetOptions(i)
                        true
                    } else {
                        false
                    }
                }
                setOnClickListener {
                    if (missing) {
                        Toast.makeText(
                            this@MainActivity,
                            I18n.tr("Este preset não respondeu na leitura. " +
                                "Reconecte na aba Pedal para ler de novo."),
                            Toast.LENGTH_LONG,
                        ).show()
                    } else if (bankPresets != null || demo) {
                        selectSlot(i, goPedal = true)
                    } else {
                        connectFlow()
                    }
                }
            }
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            grid.addView(slot, lp)
        }
        column.addView(grid)
        if (fullBank() != null) {
            column.addView(
                bigButton("Exportar os 36 presets (.atkg)", primary = false) {
                    exportBank()
                },
            )
        }
        column.addView(
            bigButton("Importar arquivo dos 36 presets (.atkg)", primary = false) {
                pickImport()
            },
        )
        column.addView(
            text(
                "O arquivo .atkg é a imagem dos 36 presets, o mesmo " +
                    "formato de compartilhar do app original. Importar " +
                    "guarda na biblioteca e só grava no pedal com a " +
                    "sua confirmação, com backup antes.",
                12f,
                muted,
            ).apply { setPadding(dp(4), dp(4), dp(4), 0) },
        )
    }


    private fun presetOptions(i: Int) {
        val nome = localNames[i]
        AlertDialog.Builder(this)
            .setTitle(
                I18n.tr("Preset ${slotLabel(i)}" +
                    if (nome != null) ": $nome" else ""),
            )
            .setItems(
                (arrayOf(
                    "Trocar de lugar com outro preset",
                    "Copiar para outro preset",
                    "Renomear neste aparelho",
                    "Exportar este preset (.tkg)",
                )).map { I18n.tr(it) }.toTypedArray(),
            ) { _, which ->
                when (which) {
                    0 -> chooseSlotDialog(
                        "Trocar ${slotLabel(i)} com qual preset?",
                    ) { other ->
                        if (other != i) swapOrCopy(i, other, swap = true)
                    }
                    1 -> chooseSlotDialog(
                        "Copiar ${slotLabel(i)} para qual preset?",
                    ) { other ->
                        if (other != i) swapOrCopy(i, other, swap = false)
                    }
                    2 -> renameLocal(i)
                    3 -> {
                        val bytes = fullBank()?.get(i)
                        if (bytes == null) {
                            Toast.makeText(
                                this,
                                I18n.tr("Leia os 36 presets antes de exportar."),
                                Toast.LENGTH_LONG,
                            ).show()
                        } else {
                            exportTkg(
                                localNames[i]
                                    ?: "preset-${slotLabel(i)}",
                                bytes,
                            )
                        }
                    }
                }
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun renameLocal(i: Int) {
        val input = EditText(this).apply {
            setText(localNames[i] ?: "")
            hint = I18n.tr("Nome só neste aparelho")
        }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Renomear o preset ${slotLabel(i)}"))
            .setMessage(
                I18n.tr("O nome fica guardado só neste aparelho, o pedal " +
                    "não guarda nome. Deixe vazio para apagar."),
            )
            .setView(input)
            .setPositiveButton(I18n.tr("Guardar")) { _, _ ->
                val nome = input.text.toString().trim()
                if (nome.isBlank()) {
                    localNames.remove(i)
                } else {
                    localNames[i] = nome
                }
                saveLocalNames()
                if (i == slotIndex && source == Source.PEDAL) {
                    presetName = displayPresetName(i)
                }
                render()
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    /**
     * Trocar dois presets de lugar ou copiar um para outro
     * slot, pelo caminho seguro dos 36: backup antes, gravar
     * um por vez com leitura de volta, commit e conferência
     * final. Os nomes locais acompanham o preset.
     */
    private fun swapOrCopy(from: Int, to: Int, swap: Boolean) {
        CrashCapture.breadcrumb(
            if (swap) {
                "trocar presets de lugar início"
            } else {
                "copiar preset início"
            },
        )
        if (!canWriteNow()) return
        val bank = fullBank() ?: return
        val title = if (swap) {
            "Trocar ${slotLabel(from)} com ${slotLabel(to)}?"
        } else {
            "Copiar ${slotLabel(from)} para ${slotLabel(to)}?"
        }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr(title))
            .setMessage(
                I18n.tr(if (swap) {
                    "Os dois presets trocam de lugar no pedal. " +
                        "Antes, um backup dos 36 de agora fica " +
                        "guardado na biblioteca, com data."
                } else {
                    "Isso substitui o preset ${slotLabel(to)} " +
                        "pelo ${slotLabel(from)}. Antes, um backup " +
                        "dos 36 de agora fica guardado na " +
                        "biblioteca, com data."
                }),
            )
            .setPositiveButton(I18n.tr(if (swap) "Trocar" else "Copiar")) { _, _ ->
                if (!createBackup(
                        if (swap) {
                            "antes de trocar ${slotLabel(from)} " +
                                "com ${slotLabel(to)}"
                        } else {
                            "antes de copiar ${slotLabel(from)} " +
                                "para ${slotLabel(to)}"
                        },
                    )
                ) {
                    Toast.makeText(
                        this,
                        I18n.tr("Não consegui guardar o backup atual. " +
                            "Nada foi gravado."),
                        Toast.LENGTH_LONG,
                    ).show()
                    return@setPositiveButton
                }
                val next = bank.map { it.copyOf() }.toMutableList()
                if (swap) {
                    val tmp = next[from]
                    next[from] = next[to]
                    next[to] = tmp
                } else {
                    next[to] = bank[from].copyOf()
                }
                writingPedal = true
                bleState = "Gravando os 36 presets"
                render()
                ble.writeBank(
                    next.map { bytesToByteArray(it) },
                    bank.map { bytesToByteArray(it) },
                    slotIndex,
                ) { result ->
                    writingPedal = false
                    result.onSuccess { write ->
                        bankPresets = write.storedPresets?.map {
                            byteArrayToInts(it)
                        } ?: next
                        // Nomes locais acompanham o preset.
                        val nameFrom = localNames[from]
                        val nameTo = localNames[to]
                        if (swap) {
                            if (nameTo == null) {
                                localNames.remove(from)
                            } else {
                                localNames[from] = nameTo
                            }
                            if (nameFrom == null) {
                                localNames.remove(to)
                            } else {
                                localNames[to] = nameFrom
                            }
                        } else if (nameFrom != null) {
                            localNames[to] = nameFrom
                        }
                        saveLocalNames()
                        presetBytes = byteArrayToInts(write.currentPreset)
                        originalBytes = presetBytes.copyOf()
                        presetName = displayPresetName(slotIndex)
                        source = Source.PEDAL
                        bypassOn = false
                        bleState = "Pedal conectado"
                        markWrite()
                        saveLastRead()
                        Toast.makeText(
                            this,
                            I18n.tr(if (swap) {
                                "Presets ${slotLabel(from)} e " +
                                    "${slotLabel(to)} trocaram de lugar."
                            } else {
                                "Preset ${slotLabel(from)} copiado " +
                                    "para ${slotLabel(to)}."
                            }),
                            Toast.LENGTH_LONG,
                        ).show()
                        render()
                    }.onFailure { e ->
                        bleState = "Pedal conectado"
                        AlertDialog.Builder(this)
                            .setTitle(I18n.tr("Não consegui gravar"))
                            .setMessage(
                                I18n.tr("${e.message}\n\nO backup dos 36 de " +
                                    "antes continua na biblioteca."),
                            )
                            .setPositiveButton(I18n.tr("Entendi"), null)
                            .showSafely()
                        render()
                    }
                }
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun libraryItems(): JSONArray {
        val raw = prefs
            .safeString("biblioteca", "[]") ?: "[]"
        return try {
            JSONArray(raw).sanitizedObjects(
                maxItems = 500,
                requiredArrayField = "bytes",
            )
        } catch (_: Exception) {
            JSONArray()
        }
    }

    private fun saveLibrary(items: JSONArray) {
        prefs.edit()
            .putString("biblioteca", items.toString()).apply()
        cachedLibrary = items
        cachedLibraryRaw = items.toString()
    }

    /**
     * Biblioteca para desenhar, sem reanalisar o JSON inteiro a
     * cada redesenho. Quem altera usa libraryItems e saveLibrary,
     * que atualiza o cache. O retorno daqui é só leitura.
     */
    private fun libraryItemsCached(): JSONArray {
        val raw = prefs.safeString("biblioteca", "[]") ?: "[]"
        val cached = cachedLibrary
        if (cached != null && cachedLibraryRaw == raw) return cached
        val parsed = libraryItems()
        cachedLibraryRaw = raw
        cachedLibrary = parsed
        return parsed
    }

    // Recursos da Biblioteca que não tocam o pedal: etiquetas e
    // notas com busca, comparar A e B, histórico de versões ao
    // guardar com o mesmo nome, compartilhar por link e setlists
    // de slots. Gravar no pedal segue só pelos caminhos provados.

    private fun editTagsNotes(index: Int) {
        val items = libraryItems()
        if (index !in 0 until items.length()) return
        val item = items.getJSONObject(index)
        val tags = EditText(this).apply {
            setText(item.optString("etiquetas", ""))
            hint = I18n.tr("Etiquetas separadas por vírgula")
            setTextColor(paper)
            setHintTextColor(muted)
        }
        val notes = EditText(this).apply {
            setText(item.optString("notas", ""))
            hint = I18n.tr("Notas deste preset")
            setTextColor(paper)
            setHintTextColor(muted)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(tags)
            addView(notes)
        }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Etiquetas e notas"))
            .setView(box)
            .setPositiveButton(I18n.tr("Guardar")) { _, _ ->
                item.put(
                    "etiquetas",
                    tags.text.toString().trim().take(200),
                )
                item.put(
                    "notas",
                    notes.text.toString().trim().take(500),
                )
                saveLibrary(items)
                render()
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private val presetParamNames = listOf(
        "Amp ligado", "Mod ligado", "Delay ligado",
        "Reverb ligado", "Gate", "Tipo de amp", "Ganho",
        "Agudo", "Médio", "Grave", "Volume", "Mod",
        "Velocidade do Mod", "Mix do Delay", "Tempo do Delay",
        "Decay do Reverb", "Mix do Reverb", "Cab IR",
        "LED vermelho", "LED verde", "LED azul",
    )

    private fun comparePreset(index: Int) {
        val items = libraryItemsCached()
        if (items.length() < 2) {
            safeToast("Guarde outro preset para comparar.")
            return
        }
        val names = (0 until items.length())
            .filter { it != index }
            .map {
                it to items.getJSONObject(it)
                    .optString("nome", "Preset").take(80)
            }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Comparar com qual preset?"))
            .setItems(names.map { it.second }.toTypedArray()) { _, which ->
                val other = names[which].first
                val a = jsonBytes(
                    items.getJSONObject(index).getJSONArray("bytes"),
                )
                val b = jsonBytes(
                    items.getJSONObject(other).getJSONArray("bytes"),
                )
                val diff = PresetTools.diff(a, b)
                val message = if (diff.isEmpty()) {
                    I18n.tr("Os dois presets são iguais byte a byte.")
                } else {
                    diff.joinToString("\n") { i ->
                        val label = presetParamNames
                            .getOrElse(i) { "Parâmetro $i" }
                        I18n.tr(label) + ": ${a.getOrElse(i) { 0 }} " +
                            I18n.tr("contra") +
                            " ${b.getOrElse(i) { 0 }}"
                    }
                }
                AlertDialog.Builder(this)
                    .setTitle(
                        I18n.tr("Diferenças entre presets"),
                    )
                    .setMessage(message)
                    .setPositiveButton(I18n.tr("Entendi"), null)
                    .showSafely()
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun sharePresetLink(index: Int) {
        val items = libraryItemsCached()
        if (index !in 0 until items.length()) return
        val item = items.getJSONObject(index)
        val nome = item.optString("nome", "Preset").take(80)
        val link = PresetTools.encodeLink(
            nome,
            jsonBytes(item.getJSONArray("bytes")),
        )
        if (link == null) {
            safeToast("Este preset não passou na conferência para compartilhar.")
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, nome)
            putExtra(Intent.EXTRA_TEXT, link)
        }
        try {
            startActivity(
                Intent.createChooser(
                    intent,
                    I18n.tr("Compartilhar preset"),
                ),
            )
        } catch (_: Exception) {
            val clipboard = getSystemService(
                Context.CLIPBOARD_SERVICE,
            ) as ClipboardManager
            clipboard.setPrimaryClip(
                ClipData.newPlainText("Tonka", link),
            )
            safeToast("Link do preset copiado.")
        }
    }

    private fun presetHistory(index: Int) {
        val items = libraryItems()
        if (index !in 0 until items.length()) return
        val item = items.getJSONObject(index)
        val history = item.optJSONArray("historico") ?: JSONArray()
        if (history.length() == 0) {
            safeToast("Sem versões anteriores deste preset.")
            return
        }
        val labels = (0 until history.length()).map { i ->
            val at = history.getJSONObject(i).optLong("quando", 0L)
            I18n.tr("Versão de ${whenLabel(at)}")
        }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Histórico de versões"))
            .setItems(labels.toTypedArray()) { _, which ->
                val old = history.getJSONObject(which)
                val currentBytes = item.getJSONArray("bytes")
                val kept = JSONArray()
                kept.put(
                    JSONObject()
                        .put("quando", System.currentTimeMillis())
                        .put("bytes", currentBytes),
                )
                for (i in 0 until history.length()) {
                    if (i != which && kept.length() < 10) {
                        kept.put(history.getJSONObject(i))
                    }
                }
                item.put("bytes", old.getJSONArray("bytes"))
                item.put("historico", kept)
                saveLibrary(items)
                safeToast("Versão anterior restaurada na biblioteca. O pedal não foi tocado.")
                render()
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun setlists(): JSONArray {
        val raw = prefs.safeString("setlists", "[]") ?: "[]"
        return try {
            JSONArray(raw).sanitizedObjects(
                maxItems = 50,
                requiredArrayField = "slots",
            )
        } catch (_: Exception) {
            JSONArray()
        }
    }

    private fun saveSetlists(items: JSONArray) {
        prefs.edit().putString("setlists", items.toString()).apply()
    }

    private fun newSetlist() {
        val input = EditText(this).apply {
            hint = I18n.tr("Nome da setlist")
            setTextColor(paper)
            setHintTextColor(muted)
        }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Nova setlist"))
            .setMessage(
                I18n.tr(
                    "Depois do nome, escolha os presets do pedal " +
                        "na ordem da apresentação, um por vez.",
                ),
            )
            .setView(input)
            .setPositiveButton(I18n.tr("Continuar")) { _, _ ->
                val nome = input.text.toString().trim()
                    .ifBlank { "Setlist" }.take(80)
                pickSetlistSlot(nome, mutableListOf())
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun pickSetlistSlot(nome: String, chosen: MutableList<Int>) {
        val labels = (0 until 36).map { slotLabel(it) } +
            I18n.tr("Terminar setlist")
        AlertDialog.Builder(this)
            .setTitle(
                I18n.tr(
                    if (chosen.isEmpty()) {
                        "Escolha o primeiro preset"
                    } else {
                        "Setlist até aqui: " + chosen.joinToString(
                            ", ",
                        ) { slotLabel(it) }
                    },
                ),
            )
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == 36) {
                    if (chosen.isEmpty()) {
                        safeToast("Setlist vazia não foi guardada.")
                    } else {
                        val all = setlists()
                        val slots = JSONArray()
                        PresetTools.sanitizeSlots(chosen)
                            .forEach { slots.put(it) }
                        all.put(
                            JSONObject().put("nome", nome)
                                .put("slots", slots),
                        )
                        saveSetlists(all)
                        safeToast("Setlist guardada na biblioteca.")
                        render()
                    }
                } else {
                    chosen.add(which)
                    pickSetlistSlot(nome, chosen)
                }
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun openSetlist(index: Int) {
        val all = setlists()
        if (index !in 0 until all.length()) return
        val item = all.getJSONObject(index)
        val slotsJson = item.optJSONArray("slots") ?: JSONArray()
        val slots = PresetTools.sanitizeSlots(
            (0 until slotsJson.length()).map { slotsJson.optInt(it, -1) },
        )
        if (slots.isEmpty()) {
            safeToast("Esta setlist está vazia.")
            return
        }
        val labels = slots.map { slot ->
            slotLabel(slot) +
                (localNames[slot]?.let { " · $it" } ?: "")
        }
        AlertDialog.Builder(this)
            .setTitle(
                I18n.tr(item.optString("nome", "Setlist").take(80)),
            )
            .setItems(labels.toTypedArray()) { _, which ->
                if (bankPresets != null || demo) {
                    selectSlot(slots[which], goPedal = true)
                } else {
                    safeToast(
                        "Conecte no pedal para trocar de preset " +
                            "pela setlist.",
                    )
                }
            }
            .setNegativeButton(I18n.tr("Fechar"), null)
            .showSafely()
    }

    private fun deleteSetlist(index: Int) {
        val all = setlists()
        if (index !in 0 until all.length()) return
        val kept = JSONArray()
        for (i in 0 until all.length()) {
            if (i != index) kept.put(all.getJSONObject(i))
        }
        saveSetlists(kept)
        render()
    }

    /** Link tonka://preset aberto de fora entra na biblioteca. */
    private fun handlePresetLink(intent: Intent?) {
        val data = intent?.data?.toString() ?: return
        val decoded = PresetTools.decodeLink(data) ?: return
        val (nome, bytes) = decoded
        val items = libraryItems()
        items.put(
            JSONObject().put("nome", nome)
                .put("bytes", bytesJson(bytes)),
        )
        saveLibrary(items)
        safeToast("Preset do link guardado na biblioteca.")
        if (tab != "Biblioteca") goTab("Biblioteca") else render()
    }

    private fun setlistsSection(column: LinearLayout) {
        column.addView(
            text("Setlists", 18f, paper, bold = true)
                .apply { setPadding(0, dp(20), 0, dp(4)) },
        )
        column.addView(
            text(
                "Ordem de presets do pedal para a apresentação. " +
                    "Toque numa setlist e depois no preset para " +
                    "trocar nele, com o pedal conectado.",
                13f,
                muted,
            ).apply { setPadding(0, 0, 0, dp(8)) },
        )
        val all = setlists()
        for (i in 0 until all.length()) {
            val item = all.getJSONObject(i)
            val slotsJson = item.optJSONArray("slots") ?: JSONArray()
            val slots = PresetTools.sanitizeSlots(
                (0 until slotsJson.length())
                    .map { slotsJson.optInt(it, -1) },
            )
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(blockBg, 16, cardLine)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            texts.addView(
                text(
                    item.optString("nome", "Setlist").take(80),
                    14f, paper, bold = true,
                ),
            )
            texts.addView(
                text(
                    slots.joinToString(", ") { slotLabel(it) },
                    12.5f, muted,
                ),
            )
            row.addView(
                texts,
                LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                ),
            )
            row.addView(smallButton("Abrir") { openSetlist(i) })
            row.addView(smallButton("Apagar") { deleteSetlist(i) })
            column.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) },
            )
        }
        column.addView(
            bigButton("Nova setlist", primary = false) {
                newSetlist()
            },
        )
    }

    private fun libraryTab(column: LinearLayout) {
        column.addView(text("Biblioteca", if (wide()) 32f else 24f, paper, bold = true).apply {
            setPadding(0, dp(18), 0, dp(6))
        })
        val items = libraryItemsCached()
        if (items.length() > 0) {
            val searchRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val searchInput = EditText(this).apply {
                setText(libraryQuery)
                hint = I18n.tr("Buscar por nome, etiqueta ou nota")
                setTextColor(paper)
                setHintTextColor(muted)
                minimumHeight = dp(48)
            }
            searchRow.addView(
                searchInput,
                LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                ),
            )
            searchRow.addView(smallButton("Buscar") {
                libraryQuery = searchInput.text.toString().trim()
                render()
            })
            if (libraryQuery.isNotBlank()) {
                searchRow.addView(smallButton("Limpar") {
                    libraryQuery = ""
                    render()
                })
            }
            column.addView(searchRow)
        }
        if (items.length() == 0) {
            column.addView(
                text(
                    "Nenhum preset guardado neste celular ainda. Importe um arquivo do Tonka ou guarde o preset atual.",
                    13f,
                    muted,
                ).apply { setPadding(0, 0, 0, dp(12)) },
            )
        }
        val itemsGrid = GridLayout(this).apply {
            columnCount = if (wide()) 2 else 1
        }
        val visible = (0 until items.length()).filter { i ->
            val item = items.getJSONObject(i)
            PresetTools.matches(
                libraryQuery,
                item.optString("nome", "Preset"),
                item.optString("etiquetas", ""),
                item.optString("notas", ""),
            )
        }
        if (items.length() > 0 && visible.isEmpty()) {
            column.addView(
                text(
                    "Nenhum preset encontrado para essa busca.",
                    13f,
                    muted,
                ).apply { setPadding(0, dp(8), 0, dp(12)) },
            )
        }
        for (i in visible) {
            val item = items.getJSONObject(i)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(pal.card, 18, pal.line)
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            row.addView(
                text(item.optString("nome", "Preset").take(80), 15f, paper, bold = true),
            )
            val tagsText = item.optString("etiquetas", "").trim()
            val notesText = item.optString("notas", "").trim()
            if (tagsText.isNotBlank() || notesText.isNotBlank()) {
                row.addView(
                    text(
                        listOf(tagsText, notesText)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ").take(300),
                        12.5f,
                        muted,
                    ).apply { setPadding(0, dp(4), 0, 0) },
                )
            }
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            }
            row.addView(actions)
            actions.addView(smallButton("Abrir") {
                presetBytes = jsonBytes(item.getJSONArray("bytes"))
                originalBytes = presetBytes.copyOf()
                presetName = item.optString("nome", "Preset").take(80)
                source = Source.BIBLIOTECA
                goTab("Pedal")
            })
            actions.addView(smallButton("Gravar no pedal") {
                saveLibraryItemToPedal(
                    item.optString("nome", "Preset").take(80),
                    jsonBytes(item.getJSONArray("bytes")),
                )
            })
            actions.addView(smallButton("Exportar") {
                val nome = item.optString("nome", "Preset").take(80)
                val bytes = jsonBytes(item.getJSONArray("bytes"))
                AlertDialog.Builder(this)
                    .setTitle(I18n.tr("Exportar \"$nome\""))
                    .setItems(
                        (arrayOf(
                            "Arquivo .tkg, um preset, formato do app original",
                            "Arquivo JSON do Tonka, com o nome junto",
                        )).map { I18n.tr(it) }.toTypedArray(),
                    ) { _, which ->
                        if (which == 0) {
                            exportTkg(nome, bytes)
                        } else {
                            exportPreset(nome, bytes)
                        }
                    }
                    .setNegativeButton(I18n.tr("Cancelar"), null)
                    .showSafely()
            })
            val moreActions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            row.addView(moreActions)
            moreActions.addView(smallButton("Etiquetas") {
                editTagsNotes(i)
            })
            moreActions.addView(smallButton("Comparar") {
                comparePreset(i)
            })
            moreActions.addView(smallButton("Compartilhar") {
                sharePresetLink(i)
            })
            if ((item.optJSONArray("historico")?.length() ?: 0) > 0) {
                moreActions.addView(smallButton("Histórico") {
                    presetHistory(i)
                })
            }
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            itemsGrid.addView(row, lp)
        }
        if (visible.isNotEmpty()) column.addView(itemsGrid)
        setlistsSection(column)
        val backups = backupItemsCached()
        if (backups.length() > 0) {
            column.addView(
                text("Backups dos 36 presets", 18f, paper, bold = true)
                    .apply { setPadding(0, dp(16), 0, dp(4)) },
            )
            column.addView(
                text(
                    "Guardados automaticamente antes de cada gravação, " +
                        "com data. Restaurar grava os 36 de volta, um " +
                        "por vez, com backup do estado atual antes.",
                    13f,
                    muted,
                ).apply { setPadding(0, 0, 0, dp(8)) },
            )
            for (i in 0 until backups.length()) {
                val backup = backups.getJSONObject(i)
                val nome = backup.optString("nome", "Backup dos 36").take(120)
                val bankHex = backup.optString("bank_hex", "")
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(blockBg, 16, cardLine)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                }
                row.addView(
                    text(nome, 14f, paper, bold = true),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                row.addView(smallButton("Restaurar") {
                    val presets = presetsFromBankHex(bankHex)
                    if (presets == null) {
                        Toast.makeText(
                            this,
                            I18n.tr("Este backup não passou na conferência do núcleo."),
                            Toast.LENGTH_LONG,
                        ).show()
                    } else {
                        restoreBankFlow(nome, presets)
                    }
                })
                row.addView(smallButton("Exportar") {
                    exportBankHex(nome, bankHex)
                })
                column.addView(
                    row,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) },
                )
            }
        }
        communitySection(column)
        val libraryActions = LinearLayout(this).apply {
            orientation = if (wide()) {
                LinearLayout.HORIZONTAL
            } else {
                LinearLayout.VERTICAL
            }
        }
        libraryActions.addView(
            bigButton("Guardar preset atual na biblioteca", primary = true) {
            if (source == Source.DESCONECTADO) {
                Toast.makeText(
                    this,
                    I18n.tr("Nenhum preset na tela ainda. Conecte no pedal, abra um da biblioteca ou veja a demonstração em Ajustes."),
                    Toast.LENGTH_LONG,
                ).show()
                return@bigButton
            }
            val input = EditText(this).apply { setText(presetName) }
            AlertDialog.Builder(this)
                .setTitle(I18n.tr("Nome do preset"))
                .setView(input)
                .setPositiveButton(I18n.tr("Guardar")) { _, _ ->
                    val nome = input.text.toString().trim().ifBlank { "Preset" }
                    val itemsNow = libraryItems()
                    var existing: JSONObject? = null
                    for (j in 0 until itemsNow.length()) {
                        val candidate = itemsNow.getJSONObject(j)
                        if (candidate.optString("nome", "") == nome) {
                            existing = candidate
                            break
                        }
                    }
                    if (existing != null) {
                        // Mesmo nome: a versão anterior fica no
                        // histórico, nada se perde em silêncio.
                        val history =
                            existing.optJSONArray("historico")
                                ?: JSONArray()
                        val kept = JSONArray()
                        kept.put(
                            JSONObject()
                                .put(
                                    "quando",
                                    System.currentTimeMillis(),
                                )
                                .put(
                                    "bytes",
                                    existing.getJSONArray("bytes"),
                                ),
                        )
                        for (j in 0 until history.length()) {
                            if (kept.length() < 10) {
                                kept.put(history.getJSONObject(j))
                            }
                        }
                        existing.put("historico", kept)
                        existing.put("bytes", bytesJson(presetBytes))
                        saveLibrary(itemsNow)
                        Toast.makeText(
                            this,
                            I18n.tr(
                                "Preset atualizado na biblioteca. " +
                                    "A versão anterior ficou no histórico.",
                            ),
                            Toast.LENGTH_LONG,
                        ).show()
                    } else {
                        itemsNow.put(
                            JSONObject().put("nome", nome)
                                .put("bytes", bytesJson(presetBytes)),
                        )
                        saveLibrary(itemsNow)
                        Toast.makeText(this, I18n.tr("Preset guardado na biblioteca."), Toast.LENGTH_SHORT).show()
                    }
                    render()
                }
                .setNegativeButton(I18n.tr("Cancelar"), null)
                .showSafely()
            },
            LinearLayout.LayoutParams(
                if (wide()) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                if (wide()) 1f else 0f,
            ).apply { setMargins(0, dp(6), if (wide()) dp(6) else 0, dp(6)) },
        )
        libraryActions.addView(
            bigButton("Importar arquivo de preset", primary = false) {
                pickImport()
            },
            LinearLayout.LayoutParams(
                if (wide()) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                if (wide()) 1f else 0f,
            ).apply { setMargins(if (wide()) dp(6) else 0, dp(6), 0, dp(6)) },
        )
        column.addView(libraryActions)
    }

    /**
     * Comunidade e arquivos, idêntica à prévia aprovada: abrir a
     * comunidade oficial no navegador sem guardar senha,
     * importar IR e amp validando neste aparelho, guardar aqui
     * e enviar o IR a um slot de cab com aviso de sobrescrita,
     * backup dos 36 antes, progresso e cancelar. O amp fica
     * guardado neste aparelho com o motivo exato de ainda não
     * enviar, sem escrita chutada.
     */
    private fun communitySection(column: LinearLayout) {
        column.addView(
            text("Comunidade e arquivos", 18f, paper, bold = true)
                .apply { setPadding(0, dp(20), 0, dp(4)) },
        )
        column.addView(
            text(
                "Baixe IR e amp na comunidade oficial e importe o " +
                    "arquivo aqui. O Tonka não guarda sua senha: a " +
                    "comunidade abre no navegador.",
                13f, muted,
            ).apply { setPadding(0, 0, 0, dp(10)) },
        )
        val buttons = LinearLayout(this).apply {
            orientation = if (wide()) {
                LinearLayout.HORIZONTAL
            } else {
                LinearLayout.VERTICAL
            }
        }
        fun addButton(label: String, primary: Boolean, action: () -> Unit) {
            buttons.addView(
                bigButton(label, primary = primary) { action() },
                LinearLayout.LayoutParams(
                    if (wide()) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    if (wide()) 1f else 0f,
                ).apply {
                    setMargins(
                        0, dp(4), if (wide()) dp(8) else 0, dp(4),
                    )
                },
            )
        }
        addButton("Abrir comunidade", true) { openCommunity() }
        addButton("Importar IR (.wav)", false) { pickAsset("ir") }
        addButton("Importar amp", false) { pickAsset("amp") }
        column.addView(buttons)
        column.addView(
            text("Neste aparelho", 15f, paper, bold = true)
                .apply { setPadding(0, dp(16), 0, dp(6)) },
        )
        val assets = AssetStore(this).list()
        if (assets.isEmpty()) {
            column.addView(
                text(
                    "Nenhum IR ou amp guardado neste aparelho ainda.",
                    13f, muted,
                ).apply { setPadding(0, 0, 0, dp(8)) },
            )
        }
        val grid = GridLayout(this).apply {
            columnCount = if (wide()) 2 else 1
        }
        for (item in assets) {
            grid.addView(
                assetCard(item),
                GridLayout.LayoutParams().apply {
                    width = 0
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                },
            )
        }
        if (assets.isNotEmpty()) column.addView(grid)
        column.addView(
            text("Slot do IR no pedal", 15f, paper, bold = true)
                .apply { setPadding(0, dp(16), 0, dp(4)) },
        )
        column.addView(
            text(
                "Oito slots de cab. Enviar sobrescreve o IR que " +
                    "estiver no slot escolhido. Antes de enviar, o " +
                    "Tonka guarda backup dos 36 presets e pede " +
                    "confirmação. Um slot por vez, com cada bloco " +
                    "confirmado pelo pedal.",
                13f, muted,
            ).apply { setPadding(0, 0, 0, dp(8)) },
        )
    }

    private fun assetCard(item: JSONObject): View {
        val kind = item.optString("tipo", "ir")
        val name = item.optString("nome", "arquivo").take(120)
        val meta = item.optJSONObject("meta") ?: JSONObject()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 18, pal.line)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        card.addView(
            text(
                if (kind == "ir") "IR" else "AMP",
                11f, redSoft, bold = true, spacing = 0.12f,
            ),
        )
        card.addView(text(name, 15f, paper, bold = true))
        card.addView(
            text(assetMetaText(kind, meta), 13f, muted)
                .apply { setPadding(0, dp(4), 0, 0) },
        )
        val warnings = meta.optJSONArray("warnings")
        if (warnings != null) {
            for (i in 0 until warnings.length()) {
                val message = warnings.optJSONObject(i)
                    ?.optString("message", "") ?: ""
                if (message.isNotBlank()) {
                    card.addView(
                        text(message, 12.5f, subText)
                            .apply { setPadding(0, dp(4), 0, 0) },
                    )
                }
            }
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        if (kind == "ir") {
            actions.addView(smallButton("Enviar ao pedal") {
                sendIrFlow(item)
            })
        } else {
            actions.addView(smallButton("Enviar ao pedal") {
                ampSendBlockedDialog(item)
            })
        }
        actions.addView(smallButton("Apagar") {
            AlertDialog.Builder(this)
                .setTitle(I18n.tr("Apagar arquivo guardado?"))
                .setMessage(
                    I18n.tr(
                        "\"$name\" sai deste aparelho. O pedal não muda.",
                    ),
                )
                .setPositiveButton(I18n.tr("Apagar")) { _, _ ->
                    AssetStore(this).remove(item)
                    render()
                }
                .setNegativeButton(I18n.tr("Cancelar"), null)
                .showSafely()
        })
        card.addView(actions)
        return card
    }

    private fun assetMetaText(kind: String, meta: JSONObject): String {
        if (kind == "ir") {
            val rate = meta.optInt("sample_rate", 0)
            val rateText = if (rate == 44100) {
                "44,1 kHz"
            } else {
                "$rate Hz"
            }
            val channels = meta.optInt("channels", 0)
            val channelText = when (channels) {
                1 -> I18n.tr("mono")
                2 -> I18n.tr("estéreo")
                else -> I18n.tr("$channels canais")
            }
            val frames = meta.optInt("frames", 0)
            val bits = meta.optInt("bits_per_sample", 0)
            val base = "$rateText, $bits bits, $channelText, " +
                I18n.tr("$frames amostras")
            return if (meta.optBoolean("known_slot_compatible")) {
                base + "\n" + I18n.tr("Válido para o slot de cab")
            } else {
                base + "\n" + I18n.tr(
                    "Fora do critério conhecido do slot, o envio " +
                        "converte para 44,1 kHz mono",
                )
            }
        }
        val model = meta.optString("model_format", "unknown")
        val compat = when (meta.optString("compatibility", "")) {
            "compatible_firmware_96" -> I18n.tr(
                "Formato do firmware 96, guardado neste aparelho",
            )
            "requires_firmware_97" -> I18n.tr(
                "AM4 exige firmware 97. No firmware 96 fica só " +
                    "neste aparelho",
            )
            "firmware_098_path" -> I18n.tr(
                "NAM é caminho do firmware 098. No firmware 96 " +
                    "fica só neste aparelho",
            )
            else -> I18n.tr(
                "Formato a confirmar no firmware 96 antes de enviar",
            )
        }
        return I18n.tr("Arquivo guardado neste aparelho") +
            "\n" + compat + " · " + model.uppercase(Locale.ROOT)
    }

    private fun openCommunity() {
        try {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://community.m-vave.com/"),
                ),
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                I18n.tr("Nenhum navegador neste aparelho para abrir a comunidade."),
                Toast.LENGTH_LONG,
            ).show()
        } catch (e: Exception) {
            Toast.makeText(
                this,
                I18n.tr("Não consegui abrir a comunidade: ${e.message}"),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun pickAsset(kind: String) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(
                intent,
                if (kind == "ir") reqImportIr else reqImportAmp,
            )
        } catch (_: Exception) {
            Toast.makeText(
                this,
                I18n.tr("Nenhum seletor de arquivos neste aparelho."),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun importAsset(uri: Uri, kind: String) {
        try {
            val name = displayName(uri)
                ?: if (kind == "ir") "ir.wav" else "amp"
            val limit = 4 * 1024 * 1024
            val raw = contentResolver.openInputStream(uri)
                ?.use { input ->
                    val buffer = ByteArray(limit + 1)
                    var total = 0
                    while (total <= limit) {
                        val read = input.read(
                            buffer, total, buffer.size - total,
                        )
                        if (read < 0) break
                        total += read
                    }
                    if (total > limit) {
                        throw IllegalStateException(
                            "arquivo passa do teto de 4 MiB",
                        )
                    }
                    buffer.copyOf(total)
                }
                ?: throw IllegalStateException("arquivo vazio")
            if (raw.isEmpty()) {
                throw IllegalStateException("arquivo vazio")
            }
            val hex = raw.joinToString("") { "%02x".format(it) }
            val checked = RustCore.command(
                JSONObject().put("cmd", "validate_asset")
                    .put("kind", kind)
                    .put("name", name)
                    .put("data_hex", hex),
            )
            if (!checked.optBoolean("ok")) {
                throw IllegalStateException(
                    checked.optString("error", "arquivo inválido"),
                )
            }
            val meta = checked.getJSONObject("asset")
            val saved = AssetStore(this).save(kind, name, raw, meta)
                ?: throw IllegalStateException(
                    "não consegui guardar o arquivo neste aparelho",
                )
            addDiagnostic(
                "Arquivo ${kind.uppercase(Locale.ROOT)} importado " +
                    "e validado neste aparelho: " +
                    saved.optString("nome", name),
            )
            Toast.makeText(
                this,
                I18n.tr(
                    if (kind == "ir") {
                        "IR importado, validado e guardado neste aparelho."
                    } else {
                        "Amp importado, validado e guardado neste aparelho."
                    },
                ),
                Toast.LENGTH_LONG,
            ).show()
            render()
        } catch (e: Exception) {
            Toast.makeText(
                this,
                I18n.tr("Não consegui importar: ${e.message}"),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun displayName(uri: Uri): String? {
        return try {
            contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.take(160)
                } else {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Amp ainda não envia, com o motivo exato: o transporte de
     * modelo é conhecido, mas o mapa do arquivo AM2 ou AM3 do
     * firmware 96 para o buffer de amp de 8192 bytes, com
     * nível e ganho, não está provado em fonte aberta. Escrever
     * por chute pode deixar o slot mudo, então o arquivo fica
     * guardado e validado neste aparelho.
     */
    private fun ampSendBlockedDialog(item: JSONObject) {
        val name = item.optString("nome", "amp").take(120)
        val meta = item.optJSONObject("meta") ?: JSONObject()
        val model = meta.optString("model_format", "unknown")
        val message = when (model) {
            "am4" -> I18n.tr(
                "\"$name\" é AM4, que exige firmware 97. O pedal " +
                    "está no firmware 96, então o arquivo fica só " +
                    "neste aparelho.",
            )
            "nam" -> I18n.tr(
                "\"$name\" é NAM, caminho do firmware 098. O pedal " +
                    "está no firmware 96, então o arquivo fica só " +
                    "neste aparelho.",
            )
            else -> I18n.tr(
                "\"$name\" está validado e guardado neste aparelho. " +
                    "Ainda falta a prova do mapa do arquivo AM2 ou " +
                    "AM3 do firmware 96 para o buffer de amp do " +
                    "pedal, com nível e ganho. Sem essa prova o " +
                    "Tonka não escreve no slot para não deixar o " +
                    "amp mudo por chute.",
            )
        }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Enviar amp ao pedal"))
            .setMessage(message)
            .setPositiveButton(I18n.tr("Entendi"), null)
            .showSafely()
    }

    /**
     * Enviar IR a um slot de cab: escolher slot e nível, aviso
     * de sobrescrita nomeando arquivo e slot, backup dos 36
     * antes, progresso com cancelar e erro com motivo. Sem os
     * 36 lidos o envio não começa, porque o backup é a rede de
     * segurança dos presets.
     */
    private fun sendIrFlow(item: JSONObject) {
        val name = item.optString("nome", "ir.wav").take(120)
        if (demo) {
            Toast.makeText(
                this,
                I18n.tr("Demonstração não envia nada ao pedal."),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        if (!bleReady() || identity.isBlank()) {
            Toast.makeText(
                this,
                I18n.tr(
                    "Conecte no pedal antes de enviar o IR. O botão " +
                        "Reconectar fica na tela Pedal.",
                ),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        if (fullBank() == null) {
            Toast.makeText(
                this,
                I18n.tr(
                    "Antes de enviar o Tonka precisa dos 36 presets " +
                        "lidos para o backup. Reconecte ou releia no " +
                        "diagnóstico de Ajustes.",
                ),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        if (irSending || writingPedal || readingPedal) return
        val slotLabels = Array(8) { "Slot ${it + 1}" }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Slot do IR no pedal"))
            .setItems(
                slotLabels.map { I18n.tr(it) }.toTypedArray(),
            ) { _, which ->
                chooseIrLevel(item, name, which + 1)
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun chooseIrLevel(item: JSONObject, name: String, slot: Int) {
        val levelLabel = text("50", 20f, paper, bold = true).apply {
            gravity = Gravity.CENTER
        }
        val seek = SeekBar(this).apply {
            max = 100
            progress = 50
            contentDescription = I18n.tr("Nível do cab")
            setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(
                        bar: SeekBar?, value: Int, fromUser: Boolean,
                    ) {
                        levelLabel.text = value.toString()
                    }

                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                },
            )
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(14), dp(22), dp(8))
            addView(
                text(
                    "Nível do cab, como no app original. O padrão é 50.",
                    13f, muted,
                ),
            )
            addView(levelLabel)
            addView(seek)
        }
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Nível do cab"))
            .setView(box)
            .setPositiveButton(I18n.tr("Continuar")) { _, _ ->
                confirmSendIr(item, name, slot, seek.progress)
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun confirmSendIr(
        item: JSONObject,
        name: String,
        slot: Int,
        level: Int,
    ) {
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("Sobrescrever o slot $slot?"))
            .setMessage(
                I18n.tr(
                    "O IR atual do slot $slot será substituído por " +
                        "\"$name\", nível $level. O backup dos 36 " +
                        "presets é guardado antes. O IR antigo do " +
                        "slot não tem leitura de volta conhecida, " +
                        "então ele não volta pelo Tonka.",
                ),
            )
            .setPositiveButton(I18n.tr("Sobrescrever")) { _, _ ->
                doSendIr(item, name, slot, level)
            }
            .setNegativeButton(I18n.tr("Cancelar"), null)
            .showSafely()
    }

    private fun doSendIr(
        item: JSONObject,
        name: String,
        slot: Int,
        level: Int,
    ) {
        val bytes = AssetStore(this).bytesOf(item)
        if (bytes == null) {
            Toast.makeText(
                this,
                I18n.tr("O arquivo guardado sumiu deste aparelho."),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        val hex = bytes.joinToString("") { "%02x".format(it) }
        val built = RustCore.command(
            JSONObject().put("cmd", "ir_upload_frames")
                .put("name", name)
                .put("data_hex", hex)
                .put("slot", slot)
                .put("level", level),
        )
        if (!built.optBoolean("ok")) {
            Toast.makeText(
                this,
                I18n.tr(
                    "Não consegui preparar o IR: " +
                        built.optString("error", "arquivo inválido"),
                ),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        if (!createBackup("antes de enviar IR ao slot $slot")) {
            Toast.makeText(
                this,
                I18n.tr(
                    "Não consegui guardar o backup dos 36 presets. " +
                        "O envio não começou.",
                ),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        val framesJson = built.getJSONArray("frames_hex")
        val frames = List(framesJson.length()) {
            framesJson.getString(it)
        }
        irSendCancelled = false
        irSending = true
        val progressText = text(
            "Enviando bloco 0 de ${frames.size}.",
            14f, paper,
        )
        val progressBar = ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal,
        ).apply {
            max = frames.size
            progress = 0
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(14), dp(22), dp(8))
            addView(progressText)
            addView(
                progressBar,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(12), 0, 0) },
            )
            if (built.optBoolean("truncated")) {
                addView(
                    text(
                        "O IR era mais longo que o buffer do pedal " +
                            "e foi cortado em 1358 amostras, com " +
                            "fade no fim.",
                        12.5f, muted,
                    ).apply { setPadding(0, dp(10), 0, 0) },
                )
            }
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(I18n.tr("Enviando IR ao slot $slot"))
            .setView(box)
            .setCancelable(false)
            .setNegativeButton(I18n.tr("Cancelar envio")) { _, _ ->
                irSendCancelled = true
            }
            .showSafely()
        addDiagnostic("Envio de IR ao slot $slot começou: $name")
        ble.uploadCabIr(
            framesHex = frames,
            slot = slot,
            cancelled = { irSendCancelled },
            onProgress = { done, total ->
                progressBar.progress = done
                progressText.text = I18n.tr(
                    "Enviando bloco $done de $total.",
                )
            },
        ) { result ->
            irSending = false
            try {
                dialog?.dismiss()
            } catch (_: Throwable) {
            }
            result.onSuccess {
                addDiagnostic(
                    "IR guardado no slot $slot com confirmação do pedal.",
                )
                Toast.makeText(
                    this,
                    I18n.tr(
                        "IR guardado no slot $slot. Toque com um " +
                            "preset que use esse cab para conferir " +
                            "o som.",
                    ),
                    Toast.LENGTH_LONG,
                ).show()
            }.onFailure { error ->
                addDiagnostic("Envio de IR falhou: ${error.message}")
                AlertDialog.Builder(this)
                    .setTitle(I18n.tr("O envio do IR não fechou"))
                    .setMessage(
                        I18n.tr(
                            "Motivo: ${error.message}. O backup dos " +
                                "36 presets continua na biblioteca.",
                        ),
                    )
                    .setPositiveButton(I18n.tr("Entendi"), null)
                    .showSafely()
            }
            render()
        }
    }

    private fun smallButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = I18n.tr(label)
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(if (focada) muted else paper)
            background = rounded(pal.card, 999, pal.line)
            minimumHeight = dp(48)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { action() }
        }

    private fun bigButton(label: String, primary: Boolean, action: () -> Unit): Button =
        Button(this).apply {
            text = I18n.tr(label)
            isAllCaps = false
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(if (primary) Color.WHITE else paper)
            background = rounded(
                if (primary) red else pal.card,
                if (focada) 16 else 999,
                if (primary) null else pal.line,
            )
            minimumHeight = dp(52)
            setPadding(dp(18), dp(15), dp(18), dp(15))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(6), 0, dp(6)) }
            setOnClickListener { action() }
        }

    private fun settingsTab(column: LinearLayout) {
        column.addView(text("Ajustes", if (wide()) 32f else 24f, paper, bold = true).apply {
            setPadding(0, dp(18), 0, dp(12))
        })
        if (wide()) {
            // Tablet: conexão e diagnóstico de um lado, atualização
            // e sobre do outro.
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            connectionSection(left)
            updateSection(right)
            row.addView(
                left,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1.2f,
                ).apply { setMargins(0, 0, dp(16), 0) },
            )
            row.addView(
                right,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply { setMargins(dp(16), 0, 0, 0) },
            )
            column.addView(row)
            return
        }
        connectionSection(column)
        updateSection(column)
    }

    private fun connectionSection(column: LinearLayout) {
        column.addView(text("Conexão com o pedal", 16f, redSoft, bold = true))
        column.addView(
            text(
                if (identity.isNotBlank()) {
                    "Estado: $bleState\nPedal: $identity"
                } else {
                    "Estado: $bleState"
                },
                13f,
                muted,
            ).apply { setPadding(0, dp(6), 0, dp(8)) },
        )
        column.addView(
            text(
                "Reconectar automaticamente no último pedal",
                15f,
                paper,
                bold = true,
            ).apply { setPadding(0, dp(4), 0, dp(4)) },
        )
        column.addView(
            text(
                if (lastPedalAddress.isNotBlank()) {
                    "Último pedal: ${lastPedalLabel()}, guardado só neste " +
                        "aparelho. Ao abrir o app, ele reconecta e lê " +
                        "sozinho, por tempo limitado."
                } else {
                    "Ao abrir o app, ele reconecta no último pedal e lê " +
                        "sozinho, por tempo limitado. Nenhum pedal " +
                        "guardado ainda neste aparelho."
                },
                13f,
                muted,
            ).apply { setPadding(0, 0, 0, dp(8)) },
        )
        val autoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun autoButton(label: String, value: Boolean): Button =
            Button(this).apply {
                text = I18n.tr(label)
                isAllCaps = false
                textSize = 14f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                val active = autoReconnect == value
                setTextColor(if (active) Color.WHITE else paper)
                background = rounded(
                    if (active) red else pal.card,
                    999,
                    if (active) null else pal.line,
                )
                setPadding(dp(8), dp(11), dp(8), dp(11))
                setOnClickListener {
                    if (autoReconnect != value) {
                        autoReconnect = value
                        prefs.edit()
                            .putBoolean("reconectar_automatico", value)
                            .apply()
                        render()
                        if (value && !ble.ready &&
                            lastPedalAddress.isNotBlank()
                        ) {
                            startReconnect(auto = true)
                        }
                    }
                }
            }
        autoRow.addView(
            autoButton("Ligada", true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { setMargins(0, 0, dp(5), 0) },
        )
        autoRow.addView(
            autoButton("Desligada", false),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { setMargins(dp(5), 0, 0, 0) },
        )
        column.addView(
            autoRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, dp(12)) },
        )
        column.addView(
            bigButton(
                if (lastPedalAddress.isNotBlank()) {
                    "Reconectar no ${lastPedalLabel()}"
                } else {
                    "Procurar e conectar no Tank-G v2"
                },
                primary = true,
            ) {
                startReconnect(auto = false)
            }.apply { isEnabled = !reconnecting },
        )
        if (connectedLike() && !demo) {
            column.addView(
                bigButton("Desconectar do pedal", primary = false) {
                    disconnectPedal()
                },
            )
        }
        column.addView(
            bigButton("Diagnóstico: reler o pedal", primary = false) {
                ensureBlePermissions { runFullRead(auto = false) }
            },
        )
        column.addView(
            text(
                "Conectar já lê sozinho: preset atual e os 36 presets " +
                    "guardados. O botão de diagnóstico acima só relê " +
                    "para conferir, nunca é etapa obrigatória. Gravar " +
                    "guarda backup dos 36 na biblioteca antes e confere " +
                    "lendo de volta. Feche o app oficial antes, o pedal " +
                    "aceita uma conexão por vez.",
                12f,
                muted,
            ).apply { setPadding(dp(4), dp(4), dp(4), dp(10)) },
        )
        diagnosticSection(column)
    }


    private fun markWrite() {
        lastWriteAt = System.currentTimeMillis()
        prefs.edit()
            .putLong("ultima_gravacao", lastWriteAt).apply()
    }

    private fun loadDiagnostic() {
        val raw = prefs
            .safeString("diagnostico_linhas", null) ?: return
        try {
            val arr = JSONArray(raw)
            val start = maxOf(0, arr.length() - 200)
            for (i in start until arr.length()) {
                val line = arr.optString(i, "").trim().take(240)
                if (line.isNotBlank()) diagnosticLines.add(line)
            }
        } catch (_: Exception) {
            diagnosticLines.clear()
        }
    }

    private fun saveDiagnostic() {
        val arr = JSONArray()
        diagnosticLines.forEach { arr.put(it) }
        prefs.edit()
            .putString("diagnostico_linhas", arr.toString()).apply()
    }

    /** Gravação síncrona para falha que não pode esperar. */
    private fun saveDiagnosticNow() {
        val arr = JSONArray()
        diagnosticLines.forEach { arr.put(it) }
        prefs.edit()
            .putString("diagnostico_linhas", arr.toString()).commit()
    }

    /**
     * Linha curta de diagnóstico. Mensagem longa vira resumo,
     * UUID vira o trecho curto, bytes crus nunca vão para a
     * tela e pedidos repetidos dos 36 presets viram uma linha
     * só de progresso.
     */
    private fun shortDiagnostic(msg: String): String? {
        var line = msg.replace(diagSpaceRegex, " ").trim()
        if (line.isBlank()) return null
        // Pedido e envio são etapa interna, a resposta ou a
        // confirmação já conta a história.
        if (line.startsWith("Pedindo ") || line.startsWith("Enviando ")) {
            return null
        }
        line = line.replace(diagShortUuidRegex) {
            it.groupValues[1].lowercase()
        }
        line = line.replace(diagUuidRegex, "uuid")
        // Sequência longa de bytes crus vira resumo.
        line = line.replace(diagHexRegex) {
            it.value.take(8) + "... (" + it.value.length / 2 + " bytes)"
        }
        val presetReply = diagPresetReplyRegex.matchEntire(line)
        if (presetReply != null) {
            return "Presets guardados lidos: " +
                presetReply.groupValues[1] + " de 36."
        }
        val reply = diagReplyRegex.matchEntire(line)
        if (reply != null) {
            val what = reply.groupValues[1]
                .replaceFirstChar { it.uppercase() }
            return "$what: ${reply.groupValues[2]} bytes, " +
                "${reply.groupValues[3]} notif."
        }
        val known = listOf(
            "Procurando Tank-G v2 por Bluetooth" to
                "Procurando o Tank-G v2.",
            "Conectado. Pedindo MTU" to "Conectado, abrindo o canal.",
            "Canal do pedal pronto" to "Canal do pedal pronto.",
            "Imagem remontada dos 36" to "36 presets remontados.",
            "Imagem inteira confere" to
                "Conferência da imagem inteira bateu.",
            "Leitura completa: 36" to
                "Leitura completa: 36 presets conferidos.",
        )
        for ((prefix, short) in known) {
            if (line.startsWith(prefix)) return short
        }
        if (line.startsWith("Serviço ")) {
            // Lista de serviços e características em uma linha.
            val parts = line.removePrefix("Serviço ")
                .split(": ", limit = 2)
            val chars = if (parts.size > 1) {
                parts[1].trim().trimEnd('.')
            } else {
                ""
            }
            line = if (chars.isBlank()) {
                "Serviço ${parts[0]}."
            } else {
                "Serviço ${parts[0]}: $chars."
            }
        }
        if (line.length > 110) line = line.take(107).trimEnd() + "..."
        return line
    }

    private fun addDiagnostic(msg: String) {
        val line = shortDiagnostic(msg) ?: return
        // Progresso dos 36 atualiza a mesma linha.
        if (line.startsWith("Presets guardados lidos:") &&
            diagnosticLines.lastOrNull()
                ?.startsWith("Presets guardados lidos:") == true
        ) {
            diagnosticLines[diagnosticLines.lastIndex] = line
        } else if (diagnosticLines.lastOrNull() != line) {
            diagnosticLines.add(line)
        } else {
            return
        }
        while (diagnosticLines.size > 200) diagnosticLines.removeAt(0)
        // Grava em lote: durante a leitura dos 36 são dezenas de
        // linhas, e regravar as 200 a cada uma só gastava CPU e
        // armazenamento. Uma gravação por segundo basta.
        if (!diagnosticSaveScheduled) {
            diagnosticSaveScheduled = true
            window.decorView.postDelayed({
                diagnosticSaveScheduled = false
                if (!destroying) saveDiagnostic()
            }, 1_000)
        }
    }

    private fun diagnosticGroup(line: String): String = when {
        line.contains("Backup", ignoreCase = true) -> "Backup"
        line.contains("Grav", ignoreCase = true) ||
            line.contains("confirmou", ignoreCase = true) ||
            line.contains("Restaura", ignoreCase = true) ||
            line.contains("Edição ao vivo", ignoreCase = true) ||
            line.contains("Desfazer", ignoreCase = true) ||
            line.contains("Troca de preset", ignoreCase = true) ->
            "Gravação"
        line.contains("preset", ignoreCase = true) ||
            line.contains("Leitura", ignoreCase = true) ||
            line.contains("bloco", ignoreCase = true) ||
            line.contains("nome e versão", ignoreCase = true) ||
            line.contains("byte de estado", ignoreCase = true) ||
            line.contains("Cabeçalho", ignoreCase = true) ||
            line.contains("Imagem", ignoreCase = true) ||
            line.contains("36", ignoreCase = true) -> "Leitura"
        else -> "Conexão"
    }

    private fun firmwareLabel(): String {
        val name = identity.ifBlank { lastPedalName }
        val found = firmwareSuffixRegex.find(name.trim())
        return found?.groupValues?.get(1) ?: "não lido ainda"
    }

    private fun whenLabel(at: Long): String {
        if (at <= 0L) return "ainda não"
        return SimpleDateFormat(
            I18n.dateTimePattern(),
            I18n.locale(),
        ).format(Date(at))
    }

    private fun diagnosticSummary(): String {
        val pedal = identity.ifBlank {
            lastPedalName.ifBlank { "nenhum guardado" }
        }
        val lines = mutableListOf(
            "Estado: $bleState",
            "Pedal: $pedal",
            "Firmware: ${firmwareLabel()}",
            "Última leitura: ${whenLabel(lastReadAt)}",
        )
        if (lastReadMs > 0L) {
            lines.add(
                "Tempo da última leitura: " +
                    String.format(
                        I18n.locale(), "%.1f", lastReadMs / 1000.0,
                    ) + " s",
            )
        }
        lines.add("Última gravação: ${whenLabel(lastWriteAt)}")
        lines.add("Linhas guardadas: ${diagnosticLines.size} de 200")
        if (CrashCapture.hasRenderFailure(this)) {
            lines.add("Falha de desenho guardada")
        }
        if (CrashCapture.hasSaved(this)) {
            lines.add("Queda guardada")
        }
        return lines.joinToString("\n") { I18n.tr(it) }
    }

    private fun diagnosticTextForCopy(): String {
        // Falha de desenho e queda guardada entram sempre na
        // cópia, mesmo desconectado, sem pedal guardado e com
        // zero linhas. Era a cópia vazia do relato real.
        val grouped = StringBuilder()
        var group = ""
        for (line in diagnosticLines) {
            val g = diagnosticGroup(line)
            if (g != group) {
                group = g
                if (grouped.isNotEmpty()) grouped.append("\n")
                grouped.append(I18n.tr(g)).append("\n")
            }
            val safe = line.replace(diagHexRegex) {
                it.value.take(8) + "... (" + it.value.length / 2 +
                    " bytes)"
            }
            grouped.append("- ").append(I18n.tr(safe)).append("\n")
        }
        return DiagnosticGuard.assembleCopy(
            header = I18n.tr(
                "Tonka ${BuildConfig.VERSION_NAME}, diagnóstico",
            ),
            summary = diagnosticSummary(),
            groupedLines = grouped.toString(),
            renderFailureTitle = I18n.tr("Falha de desenho guardada"),
            renderFailure = CrashCapture.renderFailure(this)?.report,
            crashTitle = I18n.tr("Queda guardada"),
            savedCrash = CrashCapture.saved(this)?.report,
            emptyNote = I18n.tr(
                "Nenhuma linha, falha de desenho ou queda " +
                    "guardada neste aparelho.",
            ),
        )
    }

    private fun copySavedCrash() {
        val saved = CrashCapture.saved(this)
        if (saved == null) {
            safeToast("Nenhum diagnóstico de queda guardado.")
            return
        }
        try {
            val clipboard = getSystemService(
                Context.CLIPBOARD_SERVICE,
            ) as ClipboardManager
            clipboard.setPrimaryClip(
                ClipData.newPlainText(
                    I18n.tr("Tonka diagnóstico da queda"),
                    saved.report,
                ),
            )
            safeToast("Diagnóstico da queda copiado.", long = false)
        } catch (e: Throwable) {
            addDiagnostic("Erro ao copiar a queda: ${e.message}")
            safeToast("Não consegui copiar o diagnóstico da queda.")
        }
    }

    private fun clearSavedCrash(renderAfter: Boolean = true) {
        val ok = CrashCapture.clear(this)
        safeToast(
            if (ok) {
                "Diagnóstico da queda limpo."
            } else {
                "Não consegui limpar todo o diagnóstico da queda."
            },
            long = false,
        )
        if (renderAfter && !destroying) render()
    }

    private fun showSavedCrashIfAny() {
        if (crashDialogShown || destroying || isFinishing || isDestroyed) {
            return
        }
        val saved = CrashCapture.saved(this) ?: return
        crashDialogShown = true
        val whenText = if (saved.atMillis > 0L) {
            SimpleDateFormat(
                I18n.dateTimePattern(withSeconds = true),
                I18n.locale(),
            ).format(Date(saved.atMillis))
        } else {
            I18n.tr("hora não registrada")
        }
        val message = listOf(
            I18n.tr(
                "Guardei o diagnóstico da queda neste aparelho, com " +
                    "versão, hora, última etapa e pilha completa. " +
                    "Copie e envie para eu corrigir pela causa real, " +
                    "sem chute.",
            ),
            I18n.tr("Versão da queda: ${saved.version.ifBlank { "não registrada" }}"),
            I18n.tr("Hora da queda: $whenText"),
            I18n.tr(
                "Última etapa: " +
                    I18n.tr(saved.stage.ifBlank { "não registrada" }),
            ),
        ).joinToString("\n\n")
        try {
            AlertDialog.Builder(this)
                .setTitle(I18n.tr("O Tonka caiu na última vez"))
                .setMessage(message)
                .setPositiveButton(
                    I18n.tr("Copiar diagnóstico da queda"),
                ) { _, _ -> copySavedCrash() }
                .setNeutralButton(
                    I18n.tr("Limpar diagnóstico da queda"),
                ) { _, _ -> clearSavedCrash(renderAfter = false) }
                .setNegativeButton(I18n.tr("Fechar"), null)
                .showSafely()
        } catch (e: Throwable) {
            addDiagnostic("Erro ao mostrar a queda guardada: ${e.message}")
        }
    }

    private fun diagnosticSection(column: LinearLayout) {
        column.addView(
            text("Diagnóstico", 16f, redSoft, bold = true)
                .apply { setPadding(0, dp(10), 0, 0) },
        )
        column.addView(
            text(diagnosticSummary(), 13f, subText).apply {
                background = rounded(blockBg, 16, cardLine)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(8), 0, dp(8)) },
        )
        if (CrashCapture.hasRenderFailure(this)) {
            column.addView(
                text(
                    "Falha de desenho guardada neste aparelho, com " +
                        "etapa, aba, idioma, interface e pilha completa.",
                    13f,
                    redPale,
                    bold = true,
                ).apply {
                    background = rounded(pal.card, 16, red)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, 0, 0, dp(8)) },
            )
        }
        if (CrashCapture.hasSaved(this)) {
            column.addView(
                text(
                    "Há um diagnóstico de queda guardado neste aparelho.",
                    13f,
                    redPale,
                    bold = true,
                ).apply {
                    background = rounded(
                        blockBg,
                        16,
                        Color.argb(115, 230, 57, 70),
                    )
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, 0, 0, dp(8)) },
            )
            val crashRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            crashRow.addView(
                smallButton("Copiar diagnóstico da queda") {
                    copySavedCrash()
                },
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply { setMargins(0, 0, dp(5), 0) },
            )
            crashRow.addView(
                smallButton("Limpar diagnóstico da queda") {
                    clearSavedCrash()
                },
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply { setMargins(dp(5), 0, 0, 0) },
            )
            column.addView(
                crashRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, 0, 0, dp(8)) },
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        row.addView(
            smallButton("Copiar diagnóstico") {
                val clipboard = getSystemService(
                    Context.CLIPBOARD_SERVICE,
                ) as ClipboardManager
                clipboard.setPrimaryClip(
                    ClipData.newPlainText(
                        I18n.tr("Tonka diagnóstico"),
                        diagnosticTextForCopy(),
                    ),
                )
                Toast.makeText(
                    this,
                    I18n.tr("Diagnóstico copiado."),
                    Toast.LENGTH_SHORT,
                ).show()
            },
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply { setMargins(0, 0, dp(5), 0) },
        )
        row.addView(
            smallButton("Limpar diagnóstico") {
                if (diagnosticLines.isEmpty() &&
                    !CrashCapture.hasRenderFailure(this)
                ) {
                    Toast.makeText(
                        this,
                        I18n.tr("O diagnóstico já está vazio."),
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    AlertDialog.Builder(this)
                        .setTitle(I18n.tr("Limpar o diagnóstico?"))
                        .setMessage(
                            I18n.tr("Apaga as linhas guardadas neste " +
                                "aparelho. Não mexe no pedal, " +
                                "nos presets nem nos backups."),
                        )
                        .setPositiveButton(I18n.tr("Limpar")) { _, _ ->
                            diagnosticLines.clear()
                            diagnosticOpen = false
                            CrashCapture.clearRenderFailure(this)
                            prefs.edit()
                                .remove("diagnostico_linhas")
                                .commit()
                            Toast.makeText(
                                this,
                                I18n.tr("Diagnóstico limpo."),
                                Toast.LENGTH_SHORT,
                            ).show()
                            render()
                        }
                        .setNegativeButton(I18n.tr("Cancelar"), null)
                        .showSafely()
                }
            },
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply { setMargins(dp(5), 0, 0, 0) },
        )
        column.addView(row)
        column.addView(
            smallButton(
                if (diagnosticOpen) {
                    "Ocultar detalhe"
                } else {
                    "Ver detalhe (${diagnosticLines.size} linhas)"
                },
            ) {
                diagnosticOpen = !diagnosticOpen
                render()
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(8), 0, dp(14)) },
        )
        if (!diagnosticOpen) return
        if (diagnosticLines.isEmpty()) {
            column.addView(
                text("Nenhuma linha guardada.", 13f, muted)
                    .apply { setPadding(dp(4), 0, dp(4), dp(14)) },
            )
            return
        }
        val detail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(blockBg, 16, cardLine)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        var group = ""
        for (line in diagnosticLines) {
            val g = diagnosticGroup(line)
            if (g != group) {
                group = g
                detail.addView(
                    text(g, 12f, redSoft, bold = true).apply {
                        setPadding(
                            0,
                            if (detail.childCount == 0) 0 else dp(10),
                            0,
                            dp(4),
                        )
                    },
                )
            }
            detail.addView(
                text(line, 12f, subText)
                    .apply { setPadding(0, dp(2), 0, dp(2)) },
            )
        }
        column.addView(
            detail,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, dp(14)) },
        )
    }

    private fun interfaceSection(column: LinearLayout) {
        column.addView(
            text("Interface", 16f, redSoft, bold = true).apply {
                setPadding(0, dp(14), 0, 0)
            },
        )
        column.addView(
            text(
                if (focada) {
                    "Focada: preto e vermelho contido, cadeia em " +
                        "linha e um bloco em foco por vez."
                } else {
                    "Palco limpo: cinza quente arejado, cartões " +
                        "planos e vermelho vivo como único destaque. " +
                        "Abre claro."
                },
                13f,
                muted,
            ).apply { setPadding(0, dp(6), 0, dp(8)) },
        )
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun modeButton(label: String, value: String): Button =
            Button(this).apply {
                text = I18n.tr(label)
                isAllCaps = false
                textSize = 14f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                val active = interfaceMode == value
                setTextColor(if (active) Color.WHITE else paper)
                background = rounded(
                    if (active) red else pal.card,
                    999,
                    if (active) null else pal.line,
                )
                minimumHeight = dp(48)
                setPadding(dp(8), dp(11), dp(8), dp(11))
                setOnClickListener {
                    if (interfaceMode != value) {
                        CrashCapture.breadcrumb("troca de interface")
                        interfaceMode = value
                        prefs
                            .edit().putString("interface", value).apply()
                        animateNextRender = true
                        render()
                    }
                }
            }
        row.addView(
            modeButton("Palco limpo", "palco"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { setMargins(0, 0, dp(5), 0) },
        )
        row.addView(
            modeButton("Focada", "focada"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { setMargins(dp(5), 0, 0, 0) },
        )
        column.addView(
            row,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, dp(6)) },
        )
        column.addView(
            text(
                "A escolha fica guardada neste aparelho e troca na " +
                    "hora, sem perder estado nem conexão.",
                12.5f,
                muted,
            ).apply { setPadding(0, 0, 0, dp(10)) },
        )
    }

    private fun appearanceSection(column: LinearLayout) {
        column.addView(text("Aparência", 16f, redSoft, bold = true))
        column.addView(
            text(
                when (appearance) {
                    "claro" ->
                        "Claro: cinza quente arejado, como a " +
                            "interface Palco limpo abre."
                    "oled" ->
                        "Preto OLED: fundo preto puro, sem brilho, " +
                            "cartões só no contorno. Em tela OLED os " +
                            "pixels pretos apagam de verdade."
                    else ->
                        "Escuro normal: fundo escuro com cartões " +
                            "levantados e vermelho contido."
                },
                13f,
                muted,
            ).apply { setPadding(0, dp(6), 0, dp(8)) },
        )
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun modeButton(label: String, value: String): Button =
            Button(this).apply {
                text = I18n.tr(label)
                isAllCaps = false
                textSize = 14f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                val active = appearance == value
                setTextColor(if (active) Color.WHITE else paper)
                background = rounded(
                    if (active) red else pal.card,
                    999,
                    if (active) null else pal.line,
                )
                minimumHeight = dp(48)
                setPadding(dp(8), dp(11), dp(8), dp(11))
                setOnClickListener {
                    if (appearance != value) {
                        CrashCapture.breadcrumb("troca de aparência")
                        appearance = value
                        prefs
                            .edit()
                            .putString("aparencia", value)
                            .putString(
                                "modo_escuro",
                                if (value == "oled") "oled" else "normal",
                            )
                            .apply()
                        animateNextRender = true
                        render()
                    }
                }
            }
        val options = listOf(
            "Claro" to "claro",
            "Escuro normal" to "escuro",
            "Preto OLED" to "oled",
        )
        for ((index, option) in options.withIndex()) {
            row.addView(
                modeButton(option.first, option.second),
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply {
                    setMargins(
                        if (index == 0) 0 else dp(5),
                        0,
                        if (index == options.lastIndex) 0 else dp(5),
                        0,
                    )
                },
            )
        }
        column.addView(
            row,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, dp(16)) },
        )
    }

    private fun languageSection(column: LinearLayout) {
        column.addView(text("Idioma", 16f, redSoft, bold = true))
        column.addView(
            text(
                "Português, inglês ou espanhol em toda a interface. " +
                    "Sistema segue o idioma do aparelho. A troca vale " +
                    "na hora, sem perder a conexão com o pedal.",
                13f,
                muted,
            ).apply { setPadding(0, dp(6), 0, dp(8)) },
        )
        fun langButton(label: String, value: String): Button =
            Button(this).apply {
                text = I18n.tr(label)
                isAllCaps = false
                textSize = 14f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                val active = languageChoice == value
                setTextColor(if (active) Color.WHITE else paper)
                background = rounded(
                    if (active) red else pal.card,
                    999,
                    if (active) null else pal.line,
                )
                minimumHeight = dp(48)
                setPadding(dp(8), dp(11), dp(8), dp(11))
                setOnClickListener {
                    if (languageChoice != value) {
                        // Trocar idioma mantém aba, estado e
                        // conexão: só o dicionário muda e a tela
                        // redesenha no mesmo lugar.
                        CrashCapture.breadcrumb("troca de idioma")
                        languageChoice = value
                        prefs.edit()
                            .putString("idioma", value)
                            .apply()
                        I18n.resolve(
                            value,
                            systemLanguage(),
                        )
                        animateNextRender = true
                        render()
                    }
                }
            }
        val options = listOf(
            "Sistema" to "sistema",
            "Português" to "pt",
            "English" to "en",
            "Español" to "es",
        )
        for (rowIndex in 0 until 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (colIndex in 0 until 2) {
                val (label, value) = options[rowIndex * 2 + colIndex]
                row.addView(
                    langButton(label, value),
                    LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f,
                    ).apply {
                        setMargins(
                            if (colIndex == 0) 0 else dp(5),
                            0,
                            if (colIndex == 0) dp(5) else 0,
                            0,
                        )
                    },
                )
            }
            column.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, 0, 0, if (rowIndex == 0) dp(10) else dp(16))
                },
            )
        }
    }

    private fun updateSection(column: LinearLayout) {
        languageSection(column)
        interfaceSection(column)
        appearanceSection(column)
        column.addView(text("Atualização", 16f, redSoft, bold = true))
        column.addView(
            text(
                "Versão ${BuildConfig.VERSION_NAME}. Núcleo Rust ${RustCore.version()}.",
                13f,
                muted,
            ).apply { setPadding(0, dp(6), 0, dp(8)) },
        )
        val pendingFile = pendingInstallFile
        val pendingVersion = pendingInstallVersion
        if (pendingFile != null && pendingVersion != null &&
            pendingFile.isFile
        ) {
            column.addView(
                text(
                    "Versão $pendingVersion já baixada neste aparelho.",
                    13f,
                    paper,
                ).apply { setPadding(0, 0, 0, dp(8)) },
            )
            column.addView(
                bigButton(
                    "Instalar versão $pendingVersion baixada",
                    primary = true,
                ) {
                    showInstallDialog(pendingVersion, pendingFile)
                },
            )
        }
        column.addView(bigButton("Procurar atualização", primary = false) {
            checkUpdate(manual = true)
        })
        column.addView(text("Sobre", 16f, redSoft, bold = true).apply {
            setPadding(0, dp(14), 0, dp(6))
        })
        column.addView(
            text(
                "Editor para o Tank-G v2 em português, inglês e espanhol, com interface em Kotlin e núcleo em Rust. " +
                    "Sem conta, sem nuvem e sem rastreador. A rede só é usada na atualização pelo GitHub " +
                    "e ao abrir o Ko-fi, se você tocar no botão abaixo.",
                13f,
                muted,
            ),
        )
        column.addView(text("Demonstração", 16f, redSoft, bold = true).apply {
            setPadding(0, dp(14), 0, dp(6))
        })
        column.addView(
            text(
                "Veja a cadeia de efeitos com um preset de exemplo, sem conectar no pedal. " +
                    "Fica marcado como demonstração na tela.",
                13f,
                muted,
            ).apply { setPadding(0, 0, 0, dp(4)) },
        )
        if (demo) {
            column.addView(bigButton("Sair da demonstração", primary = true) {
                closeDemo()
            })
        } else {
            column.addView(bigButton("Ver demonstração", primary = false) {
                openDemo()
            })
        }
        column.addView(text("Apoie o projeto", 16f, redSoft, bold = true).apply {
            setPadding(0, dp(14), 0, dp(6))
        })
        column.addView(
            text(
                "Se o Tonka ajudar no seu som, você pode apoiar o projeto pelo Ko-fi. " +
                    "O link abre no navegador só quando você tocar.",
                13f,
                muted,
            ).apply { setPadding(0, 0, 0, dp(4)) },
        )
        column.addView(bigButton("Abrir Ko-fi", primary = false) {
            openKofi()
        })
    }

    private fun openKofi() {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://ko-fi.com/harleynascimento"),
        )
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(
                this,
                I18n.tr("Nenhum navegador neste aparelho para abrir o Ko-fi."),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun ensureBlePermissions(action: () -> Unit) {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.BLUETOOTH_SCAN
            }
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.BLUETOOTH_CONNECT
            }
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (needed.isEmpty()) {
            action()
        } else {
            pendingBleAction = action
            requestPermissions(needed.toTypedArray(), reqBlePerms)
        }
    }

    private var pendingBleAction: (() -> Unit)? = null

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == reqBlePerms) {
            if (grantResults.isNotEmpty() &&
                grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            ) {
                permissionNeeded = false
                pendingBleAction?.invoke()
            } else {
                permissionNeeded = true
                bleState = "Sem permissão de Bluetooth"
                Toast.makeText(
                    this,
                    I18n.tr("Sem permissão de Bluetooth o Tonka não alcança o pedal. " +
                        "O botão na tela Pedal pede de novo."),
                    Toast.LENGTH_LONG,
                ).show()
                render()
            }
            pendingBleAction = null
        }
        if (requestCode == reqMicPerm) {
            if (grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            ) {
                tunerError = ""
                if (tab == "Afinador") {
                    render()
                    startTunerMic()
                }
            } else {
                tunerError = "sem-permissao"
                if (tab == "Afinador") render()
            }
        }
    }

    private fun runFullRead(auto: Boolean) {
        if (readingPedal) return
        if (!ble.ready || ble.connectedName == null) {
            if (!auto) {
                Toast.makeText(
                    this,
                    I18n.tr("Conecte no pedal antes de reler no diagnóstico."),
                    Toast.LENGTH_LONG,
                ).show()
            }
            return
        }
        CrashCapture.breadcrumb("leitura início")
        readingPedal = true
        bleState = "Lendo preset atual"
        render()
        var earlyBytes: IntArray? = null
        ble.testRead(
            // Imagem inteira só no diagnóstico manual. No fluxo
            // normal ela esperava o tempo limite inteiro no
            // firmware 96 sem responder.
            checkImage = !auto,
            onCurrent = { current ->
                CrashCapture.breadcrumb("leitura do preset atual pronta")
                // Preset atual na tela assim que lê, sem esperar
                // os 36. A grade continua como estava até fechar.
                identity = current.identity
                source = Source.PEDAL
                loopbackOn = current.loopback
                val bank = if (current.global.size >= 3) {
                    current.global[1].toInt() and 0xFF
                } else {
                    0
                }
                val loadedSlot = if (current.global.size >= 3) {
                    current.global[2].toInt() and 0xFF
                } else {
                    0
                }
                bypassOn = loadedSlot == 0xFF &&
                    current.currentPreset.all { it.toInt() == 0 }
                if (bank in 0..8 && loadedSlot in 0..3) {
                    slotIndex = bank * 4 + loadedSlot
                }
                if (!bypassOn) {
                    presetBytes = byteArrayToInts(current.currentPreset)
                    originalBytes = presetBytes.copyOf()
                    earlyBytes = presetBytes.copyOf()
                }
                presetName = displayPresetName(slotIndex)
                bleState = "Lendo os 36 presets"
                render()
            },
        ) { result ->
            result.onSuccess { read ->
                CrashCapture.breadcrumb("leitura completa")
                readingPedal = false
                if (read.elapsedMs > 0L) {
                    lastReadMs = read.elapsedMs
                    prefs
                        .edit()
                        .putLong("ultima_leitura_ms", lastReadMs)
                        .apply()
                }
                dropRetryUsed = false
                identity = read.identity
                ble.connectedAddress?.let { saveLastPedal(read.identity, it) }
                source = Source.PEDAL
                loopbackOn = read.loopback
                val bank = if (read.global.size >= 3) read.global[1].toInt() and 0xFF else 0
                val slot = if (read.global.size >= 3) read.global[2].toInt() and 0xFF else 0
                // Bypass: slot global ff e buffer zerado. Mantém
                // o último preset conhecido na tela, marcado
                // pelo botão de bypass, sem fingir que é o som.
                bypassOn = slot == 0xFF &&
                    read.currentPreset.all { it.toInt() == 0 }
                if (bank in 0..8 && slot in 0..3) slotIndex = bank * 4 + slot
                val editedDuringRead = earlyBytes != null &&
                    !presetBytes.contentEquals(earlyBytes)
                if (!bypassOn && !editedDuringRead) {
                    presetBytes = byteArrayToInts(read.currentPreset)
                    originalBytes = presetBytes.copyOf()
                } else if (!bypassOn && editedDuringRead) {
                    // Ajuste feito enquanto os 36 liam fica na
                    // tela como alterado e vai ao pedal agora.
                    originalBytes = earlyBytes?.copyOf()
                } else if (originalBytes == null) {
                    // Sem leitura anterior, mostra o guardado do
                    // slot conhecido quando os 36 fecharem.
                    val stored = read.storedPresets.getOrNull(slotIndex)
                    if (stored != null) {
                        presetBytes = byteArrayToInts(stored)
                        originalBytes = presetBytes.copyOf()
                    }
                }
                presetName = displayPresetName(slotIndex)
                // Salva já o preset atual lido. Se os guardados
                // fecharem parciais, ele continua como último
                // preset lido, sem descartar o que já leu. Em
                // bypass o buffer zerado não vira último lido.
                if (!bypassOn && !editedDuringRead) saveLastRead()
                bankWarning = read.warning
                bankPresets = read.storedPresets.map { piece ->
                    piece?.let { bytes -> byteArrayToInts(bytes) }
                }
                if (read.bankHex != null) {
                    // Backup local da leitura completa, para a
                    // etapa de escrita partir de uma cópia
                    // conferida.
                    try {
                        val dir = File(filesDir, "backups").apply { mkdirs() }
                        File(dir, "leitura-${System.currentTimeMillis()}.hex")
                            .writeText(read.bankHex)
                    } catch (_: Exception) {
                    }
                }
                bleState = "Pedal conectado"
                if (pendingLiveAfterRead) {
                    pendingLiveAfterRead = false
                    if (!bypassOn) sendLive(switchIndex = null)
                }
                if (pendingLedAfterRead) {
                    pendingLedAfterRead = false
                    if (!bypassOn && ble.ready) {
                        ble.writeLed(bytesToByteArray(presetBytes)) { result ->
                            result.onFailure { e ->
                                Toast.makeText(
                                    this,
                                    I18n.tr("Não consegui mudar o LED: ${e.message}"),
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    }
                }
                if (read.warning != null && auto) {
                    Toast.makeText(
                        this,
                        I18n.tr("Conectado e lido: ${read.identity}. " +
                            "Aviso: ${read.warning}."),
                        Toast.LENGTH_LONG,
                    ).show()
                    render()
                } else if (read.warning != null) {
                    val complete = read.storedRead == 36
                    AlertDialog.Builder(this)
                        .setTitle(
                            I18n.tr(if (complete) {
                                "Leitura completa dos 36"
                            } else {
                                "Leitura parcial, preset atual salvo"
                            }),
                        )
                        .setMessage(
                            I18n.tr("${read.identity} respondeu e o preset " +
                                "atual foi lido e salvo neste aparelho. " +
                                if (complete) {
                                    "Os 36 presets foram lidos um a um. "
                                } else {
                                    ""
                                } +
                                "Aviso: ${read.warning}. Nada foi " +
                                "escrito no pedal. O diagnóstico em " +
                                "Ajustes mostra o resumo e o detalhe " +
                                "de onde parou."),
                        )
                        .setPositiveButton(I18n.tr("Entendi"), null)
                        .showSafely()
                    render()
                } else {
                    Toast.makeText(
                        this,
                        I18n.tr("Leitura confirmada: ${read.identity}, " +
                            "36 presets recebidos."),
                        Toast.LENGTH_LONG,
                    ).show()
                    goTab("Pedal")
                }
            }.onFailure { e ->
                CrashCapture.breadcrumb("leitura falhou")
                readingPedal = false
                pendingLiveAfterRead = false
                pendingLedAfterRead = false
                bleState = "Falha na leitura"
                if (auto) {
                    Toast.makeText(
                        this,
                        I18n.tr("Conectou, mas a leitura não fechou: ${e.message}"),
                        Toast.LENGTH_LONG,
                    ).show()
                    render()
                    return@onFailure
                }
                AlertDialog.Builder(this)
                    .setTitle(I18n.tr("A leitura não fechou"))
                    .setMessage(
                        I18n.tr("${e.message}\n\nNada foi escrito no pedal. " +
                            "O diagnóstico em Ajustes mostra até onde foi."),
                    )
                    .setPositiveButton(I18n.tr("Entendi"), null)
                    .showSafely()
                render()
            }
        }
    }

    private fun pickImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, reqImport)
        } catch (_: Exception) {
            Toast.makeText(this, I18n.tr("Nenhum seletor de arquivos neste aparelho."), Toast.LENGTH_LONG)
                .show()
        }
    }

    /** Exportar os 36 lidos como arquivo .atkg de 758 bytes. */
    private fun exportBank() {
        val bank = fullBank()
        if (bank == null) {
            Toast.makeText(
                this,
                I18n.tr("Leia os 36 presets do pedal antes de exportar."),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        val pieces = JSONArray()
        bank.forEach { preset ->
            pieces.put(preset.joinToString("") { "%02x".format(it) })
        }
        val assembled = RustCore.command(
            JSONObject().put("cmd", "assemble_bank")
                .put("header_hex", "a55a")
                .put("presets_hex", pieces),
        )
        if (!assembled.optBoolean("ok")) {
            Toast.makeText(
                this,
                I18n.tr(assembled.optString("error", "Não consegui montar o arquivo.")),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        exportBankHex("tonka-36-presets", assembled.getString("bank_hex"))
    }

    private fun exportBankHex(nome: String, bankHex: String) {
        if (bankHex.length != 1516) {
            Toast.makeText(this, I18n.tr("Arquivo dos 36 inválido."), Toast.LENGTH_LONG).show()
            return
        }
        val bytes = try {
            ByteArray(bankHex.length / 2) {
                bankHex.substring(it * 2, it * 2 + 2).toInt(16).toByte()
            }
        } catch (_: Exception) {
            Toast.makeText(this, I18n.tr("Arquivo dos 36 inválido."), Toast.LENGTH_LONG).show()
            return
        }
        if (bytes.size != 758) {
            Toast.makeText(this, I18n.tr("Arquivo dos 36 inválido."), Toast.LENGTH_LONG).show()
            return
        }
        pendingExportBytes = bytes
        pendingExportText = null
        pendingExportIsBank = true
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(
                Intent.EXTRA_TITLE,
                nome.lowercase().replace(fileSlugRegex, "-") + ".atkg",
            )
        }
        try {
            startActivityForResult(intent, reqExport)
        } catch (_: Exception) {
            Toast.makeText(this, I18n.tr("Nenhum seletor de arquivos neste aparelho."), Toast.LENGTH_LONG)
                .show()
        }
    }

    /** Exportar um preset só em .tkg, os 21 bytes crus validados no núcleo. */
    private fun exportTkg(nome: String, bytes: IntArray) {
        val hex = bytes.joinToString("") { "%02x".format(it) }
        val out = RustCore.command(
            JSONObject().put("cmd", "validate_tkg").put("hex", hex),
        )
        if (!out.optBoolean("ok")) {
            Toast.makeText(
                this,
                I18n.tr(out.optString("error", "Preset inválido para .tkg.")),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        pendingExportBytes = bytesToByteArray(bytes)
        pendingExportText = null
        pendingExportIsBank = false
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(
                Intent.EXTRA_TITLE,
                nome.lowercase().replace(fileSlugRegex, "-") + ".tkg",
            )
        }
        try {
            startActivityForResult(intent, reqExport)
        } catch (_: Exception) {
            Toast.makeText(this, I18n.tr("Nenhum seletor de arquivos neste aparelho."), Toast.LENGTH_LONG)
                .show()
        }
    }

    private fun exportPreset(nome: String, bytes: IntArray) {
        val out = RustCore.command(
            JSONObject()
                .put("cmd", "export_json")
                .put("nome", nome)
                .put("bytes", bytesJson(bytes)),
        )
        if (!out.optBoolean("ok")) {
            Toast.makeText(this, I18n.tr(out.optString("error", "Não consegui exportar.")), Toast.LENGTH_LONG)
                .show()
            return
        }
        pendingExportText = out.getString("text")
        pendingExportBytes = null
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(
                Intent.EXTRA_TITLE,
                nome.lowercase().replace(fileSlugRegex, "-") + ".tonka.json",
            )
        }
        try {
            startActivityForResult(intent, reqExport)
        } catch (_: Exception) {
            Toast.makeText(this, I18n.tr("Nenhum seletor de arquivos neste aparelho."), Toast.LENGTH_LONG)
                .show()
        }
    }

    /**
     * Arquivo .atkg dos 36: valida no núcleo, guarda na
     * biblioteca como backup com data e só grava no pedal com
     * confirmação, pelo mesmo caminho seguro da restauração.
     */
    private fun importBankFile(raw: ByteArray) {
        val bankHex = raw.joinToString("") { "%02x".format(it) }
        val presets = presetsFromBankHex(bankHex)
            ?: throw IllegalStateException(
                "arquivo .atkg não passou na conferência dos 36 presets",
            )
        val now = System.currentTimeMillis()
        val whenText = SimpleDateFormat(
            I18n.dateTimePattern(withSeconds = true),
            I18n.locale(),
        ).format(Date(now))
        val nome = "Arquivo dos 36 importado em $whenText"
        val items = backupItems()
        val kept = JSONArray()
        kept.put(
            JSONObject().put("nome", nome).put("quando", now)
                .put("bank_hex", bankHex),
        )
        for (i in 0 until minOf(items.length(), 19)) {
            kept.put(items.getJSONObject(i))
        }
        prefs.edit()
            .putString("backups36", kept.toString()).apply()
        AlertDialog.Builder(this)
            .setTitle(I18n.tr("36 presets importados"))
            .setMessage(
                I18n.tr("O arquivo passou na conferência e ficou guardado na " +
                    "biblioteca como \"$nome\". Gravar no pedal agora " +
                    "substitui os 36, um por vez, com backup do estado " +
                    "atual antes e leitura de volta de cada um."),
            )
            .setPositiveButton(I18n.tr("Gravar no pedal agora")) { _, _ ->
                restoreBankFlow(nome, presets)
            }
            .setNegativeButton(I18n.tr("Só guardar"), null)
            .showSafely()
    }

    @Deprecated("resultado dos seletores")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        when (requestCode) {
            reqImportIr -> importAsset(uri, "ir")
            reqImportAmp -> importAsset(uri, "amp")
            reqImport -> {
                try {
                    val raw = contentResolver.openInputStream(uri)
                        ?.use { input ->
                            val limit = 256 * 1024
                            val buffer = ByteArray(limit + 1)
                            var total = 0
                            while (total <= limit) {
                                val read = input.read(
                                    buffer,
                                    total,
                                    buffer.size - total,
                                )
                                if (read < 0) break
                                total += read
                            }
                            if (total > limit) {
                                throw IllegalStateException(
                                    "arquivo grande demais para preset",
                                )
                            }
                            buffer.copyOf(total)
                        }
                        ?: throw IllegalStateException("arquivo vazio")
                    if (raw.size == 758 &&
                        (raw[0].toInt() and 0xFF) == 0xA5 &&
                        (raw[1].toInt() and 0xFF) == 0x5A
                    ) {
                        importBankFile(raw)
                        return
                    }
                    if (raw.size == 21) {
                        val hex = raw.joinToString("") {
                            "%02x".format(it)
                        }
                        val checked = RustCore.command(
                            JSONObject().put("cmd", "validate_tkg")
                                .put("hex", hex),
                        )
                        if (!checked.optBoolean("ok")) {
                            throw IllegalStateException(
                                checked.optString(
                                    "error",
                                    "arquivo .tkg inválido",
                                ),
                            )
                        }
                        val bytes = jsonBytes(
                            checked.getJSONObject("preset")
                                .getJSONArray("bytes"),
                        )
                        val nome = "Preset importado (.tkg)"
                        presetBytes = bytes
                        originalBytes = bytes.copyOf()
                        presetName = nome
                        source = Source.BIBLIOTECA
                        val items = libraryItems()
                        items.put(
                            JSONObject().put("nome", nome)
                                .put("bytes", bytesJson(bytes)),
                        )
                        saveLibrary(items)
                        Toast.makeText(
                            this,
                            I18n.tr("Preset .tkg importado e guardado na biblioteca."),
                            Toast.LENGTH_LONG,
                        ).show()
                        goTab("Pedal")
                        return
                    }
                    val text = String(raw, Charsets.UTF_8)
                    val out = RustCore.command(
                        JSONObject().put("cmd", "import_json").put("text", text),
                    )
                    if (!out.optBoolean("ok")) {
                        throw IllegalStateException(out.optString("error"))
                    }
                    val nome = out.optString("nome", "Preset importado").take(80)
                    val bytes = jsonBytes(
                        out.getJSONObject("preset").getJSONArray("bytes"),
                    )
                    presetBytes = bytes
                    originalBytes = bytes.copyOf()
                    presetName = nome
                    source = Source.BIBLIOTECA
                    val items = libraryItems()
                    items.put(JSONObject().put("nome", nome).put("bytes", bytesJson(bytes)))
                    saveLibrary(items)
                    Toast.makeText(
                        this,
                        I18n.tr("Preset importado e guardado na biblioteca."),
                        Toast.LENGTH_LONG,
                    ).show()
                    goTab("Pedal")
                } catch (e: Exception) {
                    Toast.makeText(
                        this,
                        I18n.tr("Não consegui importar: ${e.message}"),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
            reqExport -> {
                try {
                    val bytes = pendingExportBytes
                    val text = pendingExportText
                    if (bytes == null && text == null) return
                    contentResolver.openOutputStream(uri)?.use {
                        if (bytes != null) {
                            it.write(bytes)
                        } else {
                            it.write(text!!.toByteArray(Charsets.UTF_8))
                        }
                    }
                    Toast.makeText(
                        this,
                        I18n.tr(if (bytes != null && pendingExportIsBank) {
                            "Arquivo dos 36 presets exportado."
                        } else if (bytes != null) {
                            "Preset .tkg exportado."
                        } else {
                            "Preset exportado."
                        }),
                        Toast.LENGTH_SHORT,
                    ).show()
                } catch (e: Exception) {
                    Toast.makeText(
                        this,
                        I18n.tr("Não consegui exportar: ${e.message}"),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                pendingExportText = null
                pendingExportBytes = null
            }
        }
    }

    private fun maybeCheckUpdate() {
        if (UpdateChecker.checkedToday(this)) return
        checkUpdate(manual = false)
    }

    private fun checkUpdate(manual: Boolean) {
        if (manual) {
            restorePendingInstall(prefs)
            val file = pendingInstallFile
            val version = pendingInstallVersion
            if (file != null && version != null && file.isFile) {
                showInstallDialog(version, file)
                return
            }
        }
        if (manual) {
            Toast.makeText(
                this, I18n.tr("Procurando atualização."), Toast.LENGTH_SHORT
            ).show()
        }
        Thread {
            val release = try {
                UpdateChecker.latest().also {
                    if (it != null) UpdateChecker.markChecked(this)
                }
            } catch (_: Throwable) {
                null
            }
            runOnUiThread {
                if (destroying || isFinishing || isDestroyed) return@runOnUiThread
                when {
                    release == null -> {
                        if (manual) {
                            AlertDialog.Builder(this)
                                .setTitle(I18n.tr("Não consegui checar"))
                                .setMessage(
                                    I18n.tr("Não consegui checar atualização agora. " +
                                        "Você está na versão " +
                                        "${BuildConfig.VERSION_NAME}. " +
                                        "Confira a conexão e tente de novo.")
                                )
                                .setPositiveButton(I18n.tr("Tentar de novo")) { _, _ ->
                                    checkUpdate(manual = true)
                                }
                                .setNegativeButton(I18n.tr("Fechar"), null)
                                .showSafely()
                        }
                    }
                    UpdateChecker.isNewer(BuildConfig.VERSION_NAME, release.version) -> {
                        AlertDialog.Builder(this)
                            .setTitle(I18n.tr("Versão nova: ${release.tag}"))
                            .setMessage(
                                I18n.tr(
                                    if (I18n.lang == I18n.Lang.PT) {
                                        release.notes?.take(600)
                                            ?: "Há uma versão nova do Tonka."
                                    } else {
                                        "Há uma versão nova do Tonka."
                                    },
                                ),
                            )
                            .setPositiveButton(I18n.tr("Baixar e instalar")) { _, _ ->
                                downloadAndInstall(release)
                            }
                            .setNegativeButton(I18n.tr("Depois"), null)
                            .showSafely()
                    }
                    manual -> Toast.makeText(
                        this,
                        I18n.tr("Você já está na versão mais nova (${BuildConfig.VERSION_NAME})."),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }.start()
    }

    private fun downloadAndInstall(release: UpdateChecker.Release) {
        val cached = UpdateChecker.cachedApk(this, release)
        if (cached != null) {
            rememberDownloaded(release.version, cached)
            showInstallDialog(release.version, cached)
            return
        }
        if (release.apkUrl == null) {
            AlertDialog.Builder(this)
                .setTitle(I18n.tr("Sem APK na versão nova"))
                .setMessage(
                    I18n.tr("A versão ${release.tag} não trouxe APK para baixar. " +
                        "Tente de novo mais tarde.")
                )
                .setPositiveButton(I18n.tr("Tentar de novo")) { _, _ ->
                    checkUpdate(manual = true)
                }
                .setNegativeButton(I18n.tr("Fechar"), null)
                .showSafely()
            return
        }
        val bar = ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 100
            isIndeterminate = true
        }
        val label = text("Baixando a versão ${release.tag}.", 14f, paper)
            .apply { setPadding(0, 0, 0, dp(10)) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(8))
            addView(label)
            addView(bar)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(I18n.tr("Atualização"))
            .setView(box)
            .setCancelable(false)
            .showSafely()
        Thread {
            try {
                val file = UpdateChecker.downloadApk(this, release) { percent ->
                    runOnUiThread {
                        if (percent == null) {
                            bar.isIndeterminate = true
                            label.text = I18n.tr("Baixando a versão ${release.tag}.")
                        } else {
                            bar.isIndeterminate = false
                            bar.progress = percent
                            label.text = I18n.tr(
                                "Baixando a versão ${release.tag}: $percent%.",
                            )
                        }
                    }
                }
                runOnUiThread {
                    try { dialog?.dismiss() } catch (_: Throwable) {}
                    if (!destroying && !isFinishing && !isDestroyed) installDownloaded(release, file)
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    try { dialog?.dismiss() } catch (_: Throwable) {}
                    if (destroying || isFinishing || isDestroyed) return@runOnUiThread
                    AlertDialog.Builder(this)
                        .setTitle(I18n.tr("O download falhou"))
                        .setMessage(
                            I18n.tr((e.message ?: "Falha ao baixar a atualização.") +
                                " Nada foi instalado e a versão atual " +
                                "continua funcionando.")
                        )
                        .setPositiveButton(I18n.tr("Tentar de novo")) { _, _ ->
                            downloadAndInstall(release)
                        }
                        .setNegativeButton(I18n.tr("Fechar"), null)
                        .showSafely()
                }
            }
        }.start()
    }

    /**
     * Download pronto vira estado visível com botão Instalar, nas
     * duas interfaces e com X para fechar. Nunca depende só de o
     * instalador abrir sozinho: se a permissão ou o intent falhar,
     * o motivo aparece, tentar de novo usa o mesmo arquivo e o
     * botão continua nos Ajustes.
     */
    private fun installDownloaded(release: UpdateChecker.Release, file: File) {
        rememberDownloaded(release.version, file)
        showInstallDialog(release.version, file)
    }

    private fun showInstallDialog(version: String, file: File) {
        rememberDownloaded(version, file)
        val dialog = AlertDialog.Builder(this)
            .setTitle(I18n.tr("Atualização baixada"))
            .setMessage(
                I18n.tr(
                    "A versão $version já baixou neste aparelho. " +
                        "Toque em Instalar agora para abrir o " +
                        "instalador do Android."
                )
            )
            .setPositiveButton(I18n.tr("Instalar agora")) { _, _ ->
                tryInstall(version, file)
            }
            .setNegativeButton(I18n.tr("Depois"), null)
            .showSafely()
        if (dialog == null) {
            addDiagnostic("Diálogo de instalar não abriu")
            safeToast(
                "Atualização baixada. Toque em Instalar versão " +
                    "$version baixada nos Ajustes."
            )
            if (tab != "Ajustes") goTab("Ajustes") else render()
        }
    }

    private fun tryInstall(version: String, file: File) {
        rememberDownloaded(version, file)
        if (!ApkInstaller.canInstall(this)) {
            AlertDialog.Builder(this)
                .setTitle(I18n.tr("Permita instalar"))
                .setMessage(
                    I18n.tr(
                        "O Android precisa da sua permissão para o " +
                            "Tonka instalar a versão $version já " +
                            "baixada. Ao voltar, o botão Instalar " +
                            "continua aqui, sem baixar de novo."
                    )
                )
                .setPositiveButton(I18n.tr("Permitir instalar")) { _, _ ->
                    awaitingInstallPermission = true
                    savePendingInstall()
                    val error = ApkInstaller.requestPermission(this)
                    if (error != null) {
                        awaitingInstallPermission = false
                        savePendingInstall()
                        showInstallError(version, file, error)
                    }
                }
                .setNegativeButton(I18n.tr("Depois"), null)
                .showSafely()
            return
        }
        val error = ApkInstaller.installApk(this, file)
        if (error != null) {
            addDiagnostic("Instalador não abriu: $error")
            showInstallError(version, file, error)
        }
    }

    private fun showInstallError(version: String, file: File, error: String) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(I18n.tr("O instalador não abriu"))
            .setMessage(
                I18n.tr(
                    "A versão $version continua baixada neste " +
                        "aparelho. Motivo: $error"
                )
            )
            .setPositiveButton(I18n.tr("Tentar de novo")) { _, _ ->
                tryInstall(version, file)
            }
            .setNegativeButton(I18n.tr("Fechar"), null)
            .showSafely()
        if (dialog == null) {
            safeToast("O instalador não abriu. Motivo: $error")
            if (tab != "Ajustes") goTab("Ajustes") else render()
        }
    }
}
