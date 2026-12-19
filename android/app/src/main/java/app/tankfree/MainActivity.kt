package app.tankfree

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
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
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * TankFree, editor do Tank-G v2 em português.
 *
 * A tela segue a prévia aprovada: vinho de palco com âmbar, cartão
 * do preset, cadeia em seis blocos com botões giratórios, grade de
 * presets e abas Pedal, Presets, Biblioteca e Ajustes.
 *
 * Nesta etapa o app abre em demonstração, claramente marcada, e a
 * leitura real do pedal acontece pelo botão de teste em Ajustes,
 * só com comandos de leitura. Gravar no pedal ainda não existe.
 *
 * Em janela larga, a partir de 600dp de largura, a mesma identidade
 * vira interface de tablet: trilho lateral de navegação, duas
 * colunas na aba Pedal e grades largas nas outras abas. A detecção
 * é pela largura da janela, não pelo modelo, então vale para
 * qualquer tablet e para janela dividida, sem travar orientação.
 *
 * No celular a navegação é uma barra flutuante: pílula de vidro
 * fosco vinho, solta das bordas e de baixo, com sombra, ícone e
 * nome em cada aba e a ativa em âmbar. O conteúdo ganha respiro
 * embaixo para nada ficar escondido atrás da barra.
 */
class MainActivity : Activity() {

    private val cream = Color.parseColor("#FFF7ED")
    private val amber = Color.parseColor("#F59E0B")
    private val amberLight = Color.parseColor("#FBBF24")
    private val amberPale = Color.parseColor("#FDE68A")
    private val amberSoft = Color.parseColor("#FCD34D")
    private val muted = Color.parseColor("#CBB9A8")
    private val cardLine = Color.argb(38, 255, 247, 237)
    private val blockBg = Color.argb(18, 255, 247, 237)

    private var tab = "Pedal"
    private val tabHistory = mutableListOf<String>()

    private var demo = true
    private var presetName = "Yesterday limpo"
    private var slotIndex = 6 // preset 07 da prévia
    private var presetBytes = IntArray(21)
    private var bankPresets: List<IntArray>? = null
    private var identity = ""
    private var bleState = "Demonstração"
    private val diagnostic = StringBuilder()

    private lateinit var ble: BleClient
    private var root: FrameLayout? = null

    private val reqImport = 41
    private val reqExport = 42
    private val reqBlePerms = 43
    private var pendingExportText: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ble = BleClient(
            this,
            onLog = { msg ->
                diagnostic.append(msg).append('\n')
                if (tab == "Ajustes") render()
            },
            onState = { msg ->
                bleState = msg
                render()
            },
        )
        loadDemoPreset()
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        render()
        maybeCheckUpdate()
    }

    override fun onDestroy() {
        ble.disconnect()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Girar o tablet ou redimensionar a janela troca entre a
        // interface de celular e a de tablet sem perder o estado.
        render()
    }

    /** Janela larga de tablet, por largura e não por modelo. */
    private fun wide(): Boolean =
        resources.configuration.screenWidthDp >= 600

    private fun veryWide(): Boolean =
        resources.configuration.screenWidthDp >= 900

    @Deprecated("voltar tratado aqui")
    override fun onBackPressed() {
        // Voltar navega dentro do app e só fecha no fim da pilha.
        if (tabHistory.isNotEmpty()) {
            tab = tabHistory.removeAt(tabHistory.lastIndex)
            render()
        } else if (tab != "Pedal") {
            tab = "Pedal"
            render()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun goTab(next: String) {
        if (next == tab) return
        tabHistory.add(tab)
        tab = next
        render()
    }

    private fun loadDemoPreset() {
        val out = RustCore.command(JSONObject().put("cmd", "demo_preset"))
        if (out.optBoolean("ok")) {
            presetBytes = jsonBytes(out.getJSONObject("preset").getJSONArray("bytes"))
        }
    }

    private fun jsonBytes(arr: JSONArray): IntArray =
        IntArray(arr.length()) { arr.getInt(it) }

    private fun bytesJson(bytes: IntArray): JSONArray {
        val arr = JSONArray()
        bytes.forEach { arr.put(it) }
        return arr
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun text(
        s: String,
        size: Float,
        color: Int = cream,
        bold: Boolean = false,
        spacing: Float = 0f,
    ): TextView = TextView(this).apply {
        text = s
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
            paint.shader = RadialGradient(
                b.width() / 2f,
                0f,
                maxOf(b.width(), b.height()) * 1.1f,
                intArrayOf(
                    Color.parseColor("#4A1620"),
                    Color.parseColor("#241016"),
                    Color.parseColor("#160A0E"),
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(b, paint)
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("obrigatório na API")
        override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
    }

    private inner class KnobView(
        private val fraction: Float,
        private val sizeDp: Int = 52,
    ) : View(this) {
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(7).toFloat()
            strokeCap = Paint.Cap.ROUND
        }
        private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2B1218")
            style = Paint.Style.FILL
        }
        private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cream
            strokeWidth = dp(3).toFloat()
            strokeCap = Paint.Cap.ROUND
        }

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(dp(sizeDp), dp(sizeDp))
        }

        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            val r = c - dp(6)
            val rect = RectF(c - r, c - r, c + r, c + r)
            arc.color = Color.argb(41, 255, 247, 237)
            canvas.drawArc(rect, 135f, 270f, false, arc)
            arc.color = amber
            canvas.drawArc(rect, 135f, 270f * fraction.coerceIn(0f, 1f), false, arc)
            canvas.drawCircle(c, c, r - dp(7), body)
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
                    dp(28),
                    top + dp(20),
                    right + dp(28),
                    bottom + dp(28),
                )
            } else {
                // Respiro para o fim da rolagem passar da barra
                // flutuante: altura dela, margem de baixo e folga.
                column.setPadding(dp(20), top + dp(14), dp(20), bottom + dp(118))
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
        column.addView(topBar())
        when (tab) {
            "Pedal" -> pedalTab(column)
            "Presets" -> presetsTab(column)
            "Biblioteca" -> libraryTab(column)
            else -> settingsTab(column)
        }
        root = frame
        setContentView(frame)
    }

    private var railPadding: ((Int, Int, Int) -> Unit)? = null
    private var floatingNav: View? = null

    private fun sideRail(): View {
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(Color.argb(150, 22, 10, 14), 0)
            setPadding(dp(12), dp(24), dp(12), dp(24))
        }
        railPadding = { top, bottom, left ->
            rail.setPadding(left + dp(12), top + dp(24), dp(12), bottom + dp(24))
        }
        val logo = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        logo.addView(text("Tank", 19f, cream, bold = true))
        logo.addView(text("Free", 19f, amberLight, bold = true))
        rail.addView(logo)
        rail.addView(View(this), LinearLayout.LayoutParams(1, dp(28)))
        for (name in listOf("Pedal", "Presets", "Biblioteca", "Ajustes")) {
            val active = tab == name
            val item = text(
                name,
                14f,
                if (active) Color.parseColor("#2B1600") else muted,
                bold = active,
            ).apply {
                gravity = Gravity.CENTER
                background = rounded(
                    if (active) amber else Color.argb(18, 255, 247, 237),
                    16,
                )
                setPadding(dp(6), dp(14), dp(6), dp(14))
                setOnClickListener { goTab(name) }
            }
            rail.addView(
                item,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(5), 0, dp(5)) },
            )
        }
        rail.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        rail.addView(
            text(
                if (demo) "Demonstração" else bleState,
                11f,
                amberPale,
                bold = true,
            ).apply { gravity = Gravity.CENTER },
        )
        return rail
    }

    private fun topBar(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logoSize = if (wide()) 30f else 23f
        val logo = text("Tank", logoSize, cream, bold = true)
        val logoFree = text("Free", logoSize, amberLight, bold = true)
        row.addView(logo)
        row.addView(logoFree)
        row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val pillText = when {
            demo -> "Demonstração"
            identity.isNotBlank() -> "$identity conectado"
            else -> bleState
        }
        val pill = text(pillText, 11f, amberPale, bold = true).apply {
            background = rounded(
                Color.argb(31, 251, 191, 36),
                999,
                Color.argb(140, 251, 191, 36),
            )
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        row.addView(pill)
        return row
    }

    /** Ícone desenhado de cada aba, traço simples na cor pedida. */
    private inner class NavIconView(
        private val name: String,
        private val color: Int,
    ) : View(this) {
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = color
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
                else -> {
                    // Ajustes: três controles deslizantes.
                    line(4f, 7f, 20f, 7f)
                    line(4f, 12f, 20f, 12f)
                    line(4f, 17f, 20f, 17f)
                    dot(15f, 7f, 2.2f)
                    dot(9f, 12f, 2.2f)
                    dot(16f, 17f, 2.2f)
                }
            }
        }
    }

    /**
     * Barra flutuante do celular: pílula de vidro fosco vinho solta
     * das bordas laterais e de baixo, com sombra. Ícone e nome em
     * cada aba, ativa em âmbar com texto escuro, inativas apagadas.
     */
    private fun bottomNav(): View {
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = rounded(
                Color.argb(235, 43, 18, 24),
                32,
                Color.argb(110, 251, 191, 36),
            )
            elevation = dp(14).toFloat()
            clipToOutline = true
            setPadding(dp(8), dp(7), dp(8), dp(7))
        }
        for (name in listOf("Pedal", "Presets", "Biblioteca", "Ajustes")) {
            val active = tab == name
            val fg = if (active) Color.parseColor("#2B1600") else muted
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = if (active) rounded(amber, 999) else null
                setPadding(dp(4), dp(6), dp(4), dp(6))
                contentDescription = name
                isSelected = active
                setOnClickListener { goTab(name) }
            }
            item.addView(NavIconView(name, fg))
            item.addView(
                text(name, 11f, fg, bold = active).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(2), 0, 0)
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
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
        ).apply { setMargins(dp(16), 0, dp(16), dp(14)) }
        nav.layoutParams = lp
        return nav
    }

    private fun presetCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.argb(56, 251, 191, 36), Color.argb(13, 255, 255, 255)),
            ).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), cardLine)
            }
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        val bank = 'A' + (slotIndex / 4)
        card.addView(
            text(
                "PRESET %02d · BANCO %s".format(slotIndex + 1, bank),
                11f,
                amberSoft,
                bold = true,
                spacing = 0.16f,
            ),
        )
        card.addView(text(presetName, if (wide()) 42f else 31f, cream, bold = true).apply {
            setPadding(0, dp(5), 0, dp(4))
        })
        val sub = if (demo) {
            "Demonstração. Conecte e teste a leitura em Ajustes"
        } else {
            "Lido do pedal. Backup automático antes de gravar"
        }
        card.addView(text(sub, 13f, Color.parseColor("#E7D8C9")))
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

    private fun blocks(): List<Block> {
        val b = presetBytes
        fun typed(field: String, raw: Int): String {
            val names = when (field) {
                "mod" -> listOf("chorus", "phaser", "tremolo")
                "delay" -> listOf("analog", "tape", "dual")
                else -> listOf("sala", "mola", "nuvem")
            }
            val zone = minOf(raw / 44, 2)
            val pos = raw % 44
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
                if (demo && b[5] == 2) "clean 03" else "tipo %02d".format(b[5] + 1),
                b[5] / 8f, 5, 8, 0,
            ),
            Block(
                "CAB IR",
                if (b[17] == 0) "desligado" else "slot %02d".format(b[17]),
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

    private fun blockView(block: Block): View {
        val off = block.switchIndex != null && presetBytes[block.switchIndex] == 0
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(blockBg, 20, Color.argb(33, 255, 247, 237))
            if (wide()) {
                setPadding(dp(14), dp(18), dp(14), dp(18))
            } else {
                setPadding(dp(10), dp(12), dp(10), dp(12))
            }
            alpha = if (off) 0.45f else 1f
        }
        box.addView(text(block.title, if (wide()) 15f else 12f, cream, bold = true, spacing = 0.08f))
        box.addView(text(block.label, if (wide()) 14f else 11f, amberSoft).apply {
            setPadding(0, dp(2), 0, dp(4))
            gravity = Gravity.CENTER
        })
        val knob = KnobView(block.fraction, if (wide()) 76 else 52)
        box.addView(knob)
        var startY = 0f
        var startValue = 0
        var moved = false
        box.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.y
                    startValue = presetBytes[block.byteIndex]
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val delta = ((startY - event.y) / dp(2)).toInt()
                    if (delta != 0) moved = true
                    val next = (startValue + delta).coerceIn(0, block.max)
                    if (next != presetBytes[block.byteIndex]) {
                        presetBytes[block.byteIndex] = next
                        render()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved && block.switchIndex != null) {
                        val i = block.switchIndex
                        presetBytes[i] = if (presetBytes[i] == 0) 1 else 0
                        render()
                    }
                    v.performClick()
                    true
                }
                else -> false
            }
        }
        return box
    }

    private fun chainGrid(): View {
        val chain = GridLayout(this).apply {
            columnCount = 3
            rowCount = 2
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

    private fun quickGrid(columns: Int): View {
        val grid = GridLayout(this).apply { columnCount = columns }
        for (i in 0 until 8) {
            val on = i == slotIndex
            val slot = text(
                "%02d".format(i + 1),
                if (wide()) 19f else 15f,
                if (on) Color.parseColor("#2B1600") else cream,
                bold = true,
            ).apply {
                gravity = Gravity.CENTER
                background = rounded(if (on) amber else blockBg, 14)
                setPadding(0, if (wide()) dp(18) else dp(11), 0, if (wide()) dp(18) else dp(11))
                setOnClickListener { selectSlot(i) }
            }
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            grid.addView(slot, lp)
        }
        return grid
    }

    private fun pedalActions(vertical: Boolean): View {
        val actions = LinearLayout(this).apply {
            orientation = if (vertical) {
                LinearLayout.VERTICAL
            } else {
                LinearLayout.HORIZONTAL
            }
        }
        val save = Button(this).apply {
            text = "Salvar no pedal"
            isAllCaps = false
            textSize = if (wide()) 17f else 15f
            setTextColor(Color.parseColor("#2B1600"))
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = rounded(amberLight, 16)
            setPadding(0, dp(14), 0, dp(14))
            setOnClickListener { explainSave() }
        }
        val importBtn = Button(this).apply {
            text = "Importar"
            isAllCaps = false
            textSize = if (wide()) 17f else 15f
            setTextColor(cream)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = rounded(Color.argb(26, 255, 247, 237), 16)
            setPadding(0, dp(14), 0, dp(14))
            setOnClickListener { pickImport() }
        }
        if (vertical) {
            actions.addView(
                save,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, 0, 0, dp(10)) },
            )
            actions.addView(
                importBtn,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        } else {
            actions.addView(
                save,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f)
                    .apply { setMargins(0, 0, dp(5), 0) },
            )
            actions.addView(
                importBtn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { setMargins(dp(5), 0, 0, 0) },
            )
        }
        return actions
    }

    private fun chainHint(): View = text(
        "Arraste um bloco para ajustar. Toque para ligar ou desligar Amp, Mod, Delay e Reverb.",
        if (wide()) 14f else 12f,
        muted,
    ).apply { setPadding(dp(4), dp(8), dp(4), 0) }

    private fun pedalTab(column: LinearLayout) {
        if (wide()) {
            // Tablet em duas colunas: preset e cadeia de um lado,
            // grade de presets e ações do outro.
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            left.addView(
                presetCard(),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, 0, 0, dp(14)) },
            )
            left.addView(chainGrid())
            left.addView(chainHint())
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            right.addView(
                text("Presets rápidos", 18f, cream, bold = true).apply {
                    setPadding(dp(4), dp(2), 0, dp(10))
                },
            )
            right.addView(quickGrid(if (veryWide()) 4 else 2))
            right.addView(
                pedalActions(vertical = true),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(dp(4), dp(16), dp(4), 0) },
            )
            row.addView(
                left,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1.25f,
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
                ).apply { setMargins(0, dp(22), 0, 0) },
            )
            return
        }
        column.addView(
            presetCard(),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(18), 0, dp(14)) },
        )
        column.addView(chainGrid())
        column.addView(chainHint())
        column.addView(
            quickGrid(4),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(10), 0, 0) },
        )
        column.addView(
            pedalActions(vertical = false),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(14), 0, 0) },
        )
    }

    private fun selectSlot(i: Int) {
        slotIndex = i
        val bank = bankPresets
        if (bank != null && i < bank.size) {
            presetBytes = bank[i].copyOf()
            presetName = "Preset %02d do pedal".format(i + 1)
            demo = false
        } else if (demo) {
            presetName = if (i == 6) "Yesterday limpo" else "Preset %02d de demonstração".format(i + 1)
        }
        render()
    }

    private fun explainSave() {
        AlertDialog.Builder(this)
            .setTitle("Ainda não grava no pedal")
            .setMessage(
                "Nesta primeira versão o TankFree só lê o pedal. " +
                    "Gravar entra depois que a leitura for confirmada no seu Tank-G v2, " +
                    "sempre com backup automático dos 36 presets antes e leitura de volta " +
                    "para confirmar. Nada foi enviado ao pedal agora.",
            )
            .setPositiveButton("Entendi", null)
            .show()
    }

    private fun presetsTab(column: LinearLayout) {
        column.addView(text("Presets", if (wide()) 32f else 24f, cream, bold = true).apply {
            setPadding(0, dp(18), 0, dp(6))
        })
        column.addView(
            text(
                if (bankPresets != null) {
                    "Os 36 presets lidos do pedal. Toque para abrir na aba Pedal."
                } else {
                    "Grade dos 36 presets. Sem leitura do pedal, os nomes são de demonstração."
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
            val on = i == slotIndex
            val bankLetter = 'A' + (i / 4)
            val slot = text(
                "%d%s".format(i / 4 + 1, bankLetter),
                if (wide()) 17f else 14f,
                if (on) Color.parseColor("#2B1600") else cream,
                bold = true,
            ).apply {
                gravity = Gravity.CENTER
                background = rounded(if (on) amber else blockBg, 14)
                setPadding(0, if (wide()) dp(18) else dp(12), 0, if (wide()) dp(18) else dp(12))
                setOnClickListener {
                    selectSlot(i)
                    goTab("Pedal")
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
    }

    private fun libraryItems(): JSONArray {
        val raw = getSharedPreferences("tankfree", MODE_PRIVATE)
            .getString("biblioteca", "[]") ?: "[]"
        return try {
            JSONArray(raw)
        } catch (_: Exception) {
            JSONArray()
        }
    }

    private fun saveLibrary(items: JSONArray) {
        getSharedPreferences("tankfree", MODE_PRIVATE).edit()
            .putString("biblioteca", items.toString()).apply()
    }

    private fun libraryTab(column: LinearLayout) {
        column.addView(text("Biblioteca", if (wide()) 32f else 24f, cream, bold = true).apply {
            setPadding(0, dp(18), 0, dp(6))
        })
        val items = libraryItems()
        if (items.length() == 0) {
            column.addView(
                text(
                    "Nenhum preset guardado neste celular ainda. Importe um arquivo do TankFree ou guarde o preset atual.",
                    13f,
                    muted,
                ).apply { setPadding(0, 0, 0, dp(12)) },
            )
        }
        val itemsGrid = GridLayout(this).apply {
            columnCount = if (wide()) 2 else 1
        }
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(blockBg, 16, cardLine)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            row.addView(
                text(item.optString("nome", "Preset"), 15f, cream, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            row.addView(smallButton("Abrir") {
                presetBytes = jsonBytes(item.getJSONArray("bytes"))
                presetName = item.optString("nome", "Preset")
                goTab("Pedal")
            })
            row.addView(smallButton("Exportar") {
                exportPreset(item.optString("nome", "Preset"), jsonBytes(item.getJSONArray("bytes")))
            })
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            itemsGrid.addView(row, lp)
        }
        if (items.length() > 0) column.addView(itemsGrid)
        val libraryActions = LinearLayout(this).apply {
            orientation = if (wide()) {
                LinearLayout.HORIZONTAL
            } else {
                LinearLayout.VERTICAL
            }
        }
        libraryActions.addView(
            bigButton("Guardar preset atual na biblioteca", primary = true) {
            val input = EditText(this).apply { setText(presetName) }
            AlertDialog.Builder(this)
                .setTitle("Nome do preset")
                .setView(input)
                .setPositiveButton("Guardar") { _, _ ->
                    val nome = input.text.toString().trim().ifBlank { "Preset" }
                    val itemsNow = libraryItems()
                    itemsNow.put(
                        JSONObject().put("nome", nome).put("bytes", bytesJson(presetBytes)),
                    )
                    saveLibrary(itemsNow)
                    Toast.makeText(this, "Preset guardado na biblioteca.", Toast.LENGTH_SHORT).show()
                    render()
                }
                .setNegativeButton("Cancelar", null)
                .show()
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

    private fun smallButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            setTextColor(amberPale)
            background = rounded(Color.argb(31, 251, 191, 36), 12)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { action() }
        }

    private fun bigButton(label: String, primary: Boolean, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(if (primary) Color.parseColor("#2B1600") else cream)
            background = rounded(
                if (primary) amberLight else Color.argb(26, 255, 247, 237),
                16,
            )
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(6), 0, dp(6)) }
            setOnClickListener { action() }
        }

    private fun settingsTab(column: LinearLayout) {
        column.addView(text("Ajustes", if (wide()) 32f else 24f, cream, bold = true).apply {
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
        column.addView(text("Conexão com o pedal", 16f, amberSoft, bold = true))
        column.addView(
            text(
                "Estado: $bleState" +
                    if (identity.isNotBlank()) "\nPedal: $identity" else "",
                13f,
                muted,
            ).apply { setPadding(0, dp(6), 0, dp(8)) },
        )
        column.addView(bigButton("Procurar e conectar no Tank-G v2", primary = true) {
            ensureBlePermissions { ble.scanAndConnect() }
        })
        column.addView(bigButton("Testar leitura do pedal", primary = false) {
            ensureBlePermissions { runReadTest() }
        })
        column.addView(
            text(
                "O teste só lê: nome e versão, bloco global, preset atual e os 36 presets guardados. " +
                    "Nenhum comando de escrita é enviado. Feche o app oficial antes, o pedal aceita uma conexão por vez.",
                12f,
                muted,
            ).apply { setPadding(dp(4), dp(4), dp(4), dp(10)) },
        )
        if (diagnostic.isNotBlank()) {
            column.addView(text("Diagnóstico", 16f, amberSoft, bold = true))
            column.addView(
                text(diagnostic.toString().trim(), 12f, Color.parseColor("#E7D8C9"))
                    .apply {
                        background = rounded(blockBg, 16, cardLine)
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                    },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(8), 0, dp(14)) },
            )
        }
    }

    private fun updateSection(column: LinearLayout) {
        column.addView(text("Atualização", 16f, amberSoft, bold = true))
        column.addView(
            text(
                "Versão ${BuildConfig.VERSION_NAME}. Núcleo Rust ${RustCore.version()}.",
                13f,
                muted,
            ).apply { setPadding(0, dp(6), 0, dp(8)) },
        )
        column.addView(bigButton("Procurar atualização", primary = false) {
            checkUpdate(manual = true)
        })
        column.addView(text("Sobre", 16f, amberSoft, bold = true).apply {
            setPadding(0, dp(14), 0, dp(6))
        })
        column.addView(
            text(
                "Editor em português para o Tank-G v2, com interface em Kotlin e núcleo em Rust. " +
                    "Sem conta, sem nuvem e sem rastreador. A rede só é usada na atualização pelo GitHub " +
                    "e ao abrir o Ko-fi, se você tocar no botão abaixo.",
                13f,
                muted,
            ),
        )
        column.addView(text("Apoie o projeto", 16f, amberSoft, bold = true).apply {
            setPadding(0, dp(14), 0, dp(6))
        })
        column.addView(
            text(
                "Se o TankFree ajudar no seu som, você pode apoiar o projeto pelo Ko-fi. " +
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
                "Nenhum navegador neste aparelho para abrir o Ko-fi.",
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
            if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                pendingBleAction?.invoke()
            } else {
                Toast.makeText(
                    this,
                    "Sem permissão de Bluetooth o TankFree não alcança o pedal.",
                    Toast.LENGTH_LONG,
                ).show()
            }
            pendingBleAction = null
        }
    }

    private fun runReadTest() {
        if (ble.connectedName == null) {
            Toast.makeText(
                this,
                "Conecte no pedal antes de testar a leitura.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        bleState = "Lendo o pedal"
        render()
        ble.testRead { result ->
            result.onSuccess { read ->
                identity = read.identity
                demo = false
                val bank = if (read.global.size >= 3) read.global[1].toInt() and 0xFF else 0
                val slot = if (read.global.size >= 3) read.global[2].toInt() and 0xFF else 0
                if (bank in 0..8 && slot in 0..3) slotIndex = bank * 4 + slot
                presetBytes = IntArray(read.currentPreset.size) {
                    read.currentPreset[it].toInt() and 0xFF
                }
                presetName = "Preset %02d do pedal".format(slotIndex + 1)
                val decoded = RustCore.command(
                    JSONObject().put("cmd", "decode_bank").put("hex", read.bankHex),
                )
                if (decoded.optBoolean("ok")) {
                    val arr = decoded.getJSONArray("presets")
                    bankPresets = (0 until arr.length()).map {
                        jsonBytes(arr.getJSONObject(it).getJSONArray("bytes"))
                    }
                }
                // Backup local da leitura, para a etapa de escrita
                // partir de uma cópia conferida.
                try {
                    val dir = File(filesDir, "backups").apply { mkdirs() }
                    File(dir, "leitura-${System.currentTimeMillis()}.hex")
                        .writeText(read.bankHex)
                } catch (_: Exception) {
                }
                bleState = "Pedal conectado"
                Toast.makeText(
                    this,
                    "Leitura confirmada: ${read.identity}, 36 presets recebidos.",
                    Toast.LENGTH_LONG,
                ).show()
                goTab("Pedal")
            }.onFailure { e ->
                bleState = "Falha na leitura"
                AlertDialog.Builder(this)
                    .setTitle("A leitura não fechou")
                    .setMessage(
                        "${e.message}\n\nNada foi escrito no pedal. " +
                            "O diagnóstico em Ajustes mostra até onde foi.",
                    )
                    .setPositiveButton("Entendi", null)
                    .show()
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
            Toast.makeText(this, "Nenhum seletor de arquivos neste aparelho.", Toast.LENGTH_LONG)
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
            Toast.makeText(this, out.optString("error", "Não consegui exportar."), Toast.LENGTH_LONG)
                .show()
            return
        }
        pendingExportText = out.getString("text")
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(
                Intent.EXTRA_TITLE,
                nome.lowercase().replace(Regex("[^a-z0-9]+"), "-") + ".tankfree.json",
            )
        }
        try {
            startActivityForResult(intent, reqExport)
        } catch (_: Exception) {
            Toast.makeText(this, "Nenhum seletor de arquivos neste aparelho.", Toast.LENGTH_LONG)
                .show()
        }
    }

    @Deprecated("resultado dos seletores")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        when (requestCode) {
            reqImport -> {
                try {
                    val text = contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() }
                        ?: throw IllegalStateException("arquivo vazio")
                    val out = RustCore.command(
                        JSONObject().put("cmd", "import_json").put("text", text),
                    )
                    if (!out.optBoolean("ok")) {
                        throw IllegalStateException(out.optString("error"))
                    }
                    val nome = out.optString("nome", "Preset importado")
                    val bytes = jsonBytes(
                        out.getJSONObject("preset").getJSONArray("bytes"),
                    )
                    presetBytes = bytes
                    presetName = nome
                    val items = libraryItems()
                    items.put(JSONObject().put("nome", nome).put("bytes", bytesJson(bytes)))
                    saveLibrary(items)
                    Toast.makeText(
                        this,
                        "Preset importado e guardado na biblioteca.",
                        Toast.LENGTH_LONG,
                    ).show()
                    goTab("Pedal")
                } catch (e: Exception) {
                    Toast.makeText(
                        this,
                        "Não consegui importar: ${e.message}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
            reqExport -> {
                try {
                    val text = pendingExportText ?: return
                    contentResolver.openOutputStream(uri)?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    }
                    Toast.makeText(this, "Preset exportado.", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(
                        this,
                        "Não consegui exportar: ${e.message}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                pendingExportText = null
            }
        }
    }

    private fun maybeCheckUpdate() {
        if (UpdateChecker.checkedToday(this)) return
        checkUpdate(manual = false)
    }

    private fun checkUpdate(manual: Boolean) {
        Thread {
            val release = UpdateChecker.latest()
            UpdateChecker.markChecked(this)
            runOnUiThread {
                when {
                    release == null -> {
                        if (manual) {
                            Toast.makeText(
                                this,
                                "Não consegui checar atualização agora. " +
                                    "Você está na versão ${BuildConfig.VERSION_NAME}.",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                    UpdateChecker.isNewer(BuildConfig.VERSION_NAME, release.version) -> {
                        AlertDialog.Builder(this)
                            .setTitle("Versão nova: ${release.tag}")
                            .setMessage(
                                release.notes?.take(600)
                                    ?: "Há uma versão nova do TankFree.",
                            )
                            .setPositiveButton("Baixar e instalar") { _, _ ->
                                downloadAndInstall(release)
                            }
                            .setNegativeButton("Depois", null)
                            .show()
                    }
                    manual -> Toast.makeText(
                        this,
                        "Você já está na versão mais nova (${BuildConfig.VERSION_NAME}).",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }.start()
    }

    private fun downloadAndInstall(release: UpdateChecker.Release) {
        if (release.apkUrl == null) {
            Toast.makeText(
                this,
                "A versão nova não trouxe APK para baixar.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        Toast.makeText(this, "Baixando a atualização.", Toast.LENGTH_SHORT).show()
        Thread {
            val file = UpdateChecker.downloadApk(this, release)
            runOnUiThread {
                if (file == null) {
                    Toast.makeText(
                        this,
                        "O download da atualização falhou. Tente de novo em Ajustes.",
                        Toast.LENGTH_LONG,
                    ).show()
                } else if (!ApkInstaller.installApk(this, file)) {
                    Toast.makeText(
                        this,
                        "APK baixado, mas o instalador não abriu.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }.start()
    }
}
