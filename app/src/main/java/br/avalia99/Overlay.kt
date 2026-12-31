package br.avalia99
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*

class Overlay(private val c: Context, private val onChange: () -> Unit,
    private val onAccept: (Offer) -> Unit, private val onStop: () -> Unit) {
    private val wm = c.getSystemService(WindowManager::class.java)
    private val prefs = c.getSharedPreferences("s", Context.MODE_PRIVATE)
    val ref get() = prefs.getFloat("min", 2.0f).toDouble()
    val useHour get() = prefs.getBoolean("hour", true)
    @Volatile private var cardRect = Rect()
    @Volatile private var bubbleRect = Rect()
    fun masks() = listOf(cardRect, bubbleRect) + badgeRects
    @Volatile private var badgeRects = emptyList<Rect>()
    private val badgeViews = mutableListOf<View>()
    private var badgeState = ""

    // fica na área vazia à esquerda do preço e deixa o toque passar
    fun showBadges(list: List<Parser.Badge>, scale: Float) {
        val state = "$ref$list"
        if (state == badgeState) return
        badgeState = state
        badgeViews.forEach { wm.removeView(it) }; badgeViews.clear()
        val screen = c.resources.displayMetrics.widthPixels
        val x = (screen * 0.14).toInt(); val w = (screen * 0.50).toInt(); val h = dp(30)
        badgeRects = list.map { b ->
            val y = (b.y / scale).toInt() - h / 2
            val total = (b.pickup ?: 0.0) + (b.trip ?: 0.0)
            val est = if (b.trip != null && total > 0) b.value / total else null
            val km = est?.let { "≈R$ %.2f/km".format(BR, it) } ?: ""
            val (label, color) = when {
                b.pickup != null && b.value / b.pickup < ref -> "NÃO PEGUE" to 0
                est == null -> "ABRA P/ VER" to 3
                est < ref * 0.85 -> "FRACA $km" to 0
                est < ref * 1.15 || b.pickup == null -> "CONFIRA $km" to 1
                else -> "BOA? $km" to 2
            }
            val v = text(label, 13f, bold = true).apply { gravity = Gravity.CENTER; background = shape(COLORS[color].toInt(), 8) }
            val lp = params(x, y).apply {
                width = w; height = h; alpha = 0.8f // acima disso o Android bloqueia o toque
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            wm.addView(v, lp); badgeViews += v
            Rect(x, y, x + w, y + h)
        }
    }

    private fun dp(v: Int) = (v * c.resources.displayMetrics.density).toInt()
    private fun shape(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun text(s: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(c).apply {
        text = s; textSize = size; setTextColor(color); includeFontPadding = false
        typeface = Typeface.create(if (bold) "sans-serif" else "sans-serif-medium", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    private fun column() = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

    private val cards = column().apply { visibility = View.GONE }
    private val bubble = text("", 15f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER
        background = shape(0xFF2962FF.toInt(), 30).apply { setStroke(dp(3), Color.WHITE) }; elevation = dp(6).toFloat()
        layoutParams = LinearLayout.LayoutParams(dp(60), dp(60)).apply { gravity = Gravity.END }
    }
    private val radiusButton: TextView = text("", 13f).apply {
        setPadding(dp(8), dp(8), dp(8), dp(8))
        setOnClickListener { prefs.edit().putBoolean("radiusOn", !Radius.on(c)).apply(); changed() }
    }
    private val value = text("", 18f, bold = true).apply { setPadding(dp(8), 0, dp(8), 0) }
    private val hourButton = text("", 13f).apply { setPadding(dp(8), dp(10), dp(8), dp(4)); setOnClickListener { prefs.edit().putBoolean("hour", !useHour).apply(); changed() } }
    private val panel = column().apply {
        visibility = View.GONE; gravity = Gravity.CENTER_HORIZONTAL
        background = shape(0xF2161B22.toInt(), 18); setPadding(dp(10), dp(10), dp(10), dp(8))
        addView(text("Meu R$/km mínimo", 12f, 0xFFB0B8C4.toInt()))
        addView(LinearLayout(c).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0)
            addView(step("−", -0.1f)); addView(value); addView(step("+", 0.1f))
        })
        addView(hourButton)
        addView(radiusButton)
        addView(text("DESLIGAR", 14f, bold = true).apply {
            gravity = Gravity.CENTER; background = shape(0xFFC62828.toInt(), 12)
            setPadding(0, dp(12), 0, dp(12)); setOnClickListener { onStop() }
        }, LinearLayout.LayoutParams(-1, -2))
    }
    private val menu = column().apply {
        gravity = Gravity.END
        addView(bubble); addView(panel, LinearLayout.LayoutParams(dp(220), -2))
    }
    private val cardParams = params(dp(8), dp(70))
    private val menuParams = params(c.resources.displayMetrics.widthPixels - dp(72), dp(260))

    init {
        drag(cards, cards, cardParams) {}
        drag(bubble, menu, menuParams) {
            val open = panel.visibility == View.GONE
            panel.visibility = if (open) View.VISIBLE else View.GONE
            menuParams.x = (menuParams.x + if (open) -dp(160) else dp(160)).coerceAtLeast(0)
            wm.updateViewLayout(menu, menuParams)
        }
        track(cards) { cardRect = it }
        track(menu) { bubbleRect = it }
        wm.addView(cards, cardParams)
        wm.addView(menu, menuParams)
        refreshMenu()
    }

    private fun step(label: String, delta: Float) = text(label, 22f, Color.BLACK, true).apply {
        gravity = Gravity.CENTER; background = shape(0xFF2962FF.toInt(), 12)
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        setOnClickListener {
            val n = Math.round((ref.toFloat() + delta) * 10) / 10f
            prefs.edit().putFloat("min", n.coerceIn(1f, 8f)).apply(); changed()
        }
    }
    private fun changed() { refreshMenu(); onChange() }
    private fun refreshMenu() {
        radiusButton.text = if (Radius.on(c)) "Raio: ${Radius.km(c)} km (ligado)" else "Raio: desligado"
        val r = "%.2f".format(BR, ref)
        bubble.text = "$r\n/km"; value.text = "R$ $r"
        hourButton.text = if (useHour) "Considerar R$/h: SIM" else "Considerar R$/h: NÃO"
    }

    private var lastState = ""
    private var mode = 0
    var offerHigh: Boolean? = null
    private var placed: Boolean? = null
    private var normalY = 0
    private fun strip(o: Offer, done: Boolean) = column().apply {
        background = shape(COLORS[o.rank].toInt(), 14)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        addView(text("${LABELS[o.rank]}  •  R$ %.2f/km".format(BR, o.perKm), 15f, bold = true))
        addView(text("R$ %.2f • %.1f km".format(BR, o.value, o.km) + (if (o.minutes > 0) " • ${o.minutes} min" else "") + "\n" + o.netText, 12f).apply { setPadding(0, dp(4), 0, dp(4)) })
        addView(text(if (done) "✓ ACEITA" else "ACEITEI ESTA", 12f, bold = true).apply {
            gravity = Gravity.CENTER; background = shape(0x66000000, 8)
            setPadding(0, dp(5), 0, dp(5)); setOnClickListener { onAccept(o) }
        }, LinearLayout.LayoutParams(-1, -2))
    }
    fun render(offers: List<Offer>, accepted: Set<String> = emptySet(), compact: Boolean = false, low: Boolean = false) {
        val state = "$compact$low$offerHigh" + offers.joinToString { "${it.key}|${it.key in Parser.cardPayments}|${it.rank}|${it.key in accepted}|${Radius.label(c, it)}" }
        if (state == lastState) return // nada mudou: não redesenha
        lastState = state
        cards.removeAllViews()
        // 0 = cartão normal, 1 = faixa no topo, 2 = faixa embaixo (Lalamove, sem cobrir km e preço)
        val newMode = if (low) 2 else if (compact) 1 else 0
        if (newMode != mode) {
            if (mode == 0) normalY = cardParams.y
            mode = newMode
            placed = null
            cardParams.y = when (newMode) { 2 -> (c.resources.displayMetrics.heightPixels * 0.70).toInt(); 1 -> 0; else -> normalY }
            wm.updateViewLayout(cards, cardParams)
        }
        val side = mode == 0 && offers.size > 1 // duas ofertas: lado a lado
        cards.orientation = if (side) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (mode == 0 && offers.isNotEmpty() && offerHigh != null) {
            val screen = c.resources.displayMetrics
            val x = (screen.widthPixels - dp(if (side) 356 else 184)).coerceAtLeast(0)
            if (placed != offerHigh || side) {
                placed = offerHigh
                cardParams.x = x
                cardParams.y = if (offerHigh == true) (screen.heightPixels * 0.57).toInt() else dp(40)
                wm.updateViewLayout(cards, cardParams)
            }
        }
        cards.visibility = if (offers.isEmpty()) View.GONE else View.VISIBLE
        if (offers.isEmpty()) cardRect = Rect()
        for (o in if (mode == 0) offers.take(2) else offers) cards.addView(if (compact) strip(o, o.key in accepted) else card(o, o.key in accepted), LinearLayout.LayoutParams(dp(if (compact) 330 else if (side) 172 else 178), -2).apply { bottomMargin = dp(6); if (side) marginEnd = dp(4) })
    }

    private fun card(o: Offer, done: Boolean) = column().apply {
        val color = COLORS[o.rank].toInt()
        background = shape(0xF5161B22.toInt(), 18).apply { setStroke(dp(2), color) }
        setPadding(dp(8), dp(8), dp(8), dp(9))
        addView(text(LABELS[o.rank], 10.5f, bold = true).apply {
            gravity = Gravity.CENTER; background = shape(color, 10); setPadding(dp(2), dp(5), dp(2), dp(5))
        }, LinearLayout.LayoutParams(-1, -2))
        if (o.key in Parser.cardPayments) addView(text("⚠ CARTÃO • CONFIRA O PAGAMENTO", 10.5f, 0xFFB71C1C.toInt(), true).apply {
            gravity = Gravity.CENTER; background = shape(Color.WHITE, 10); setPadding(dp(3), dp(5), dp(3), dp(5))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        addView(text("R$ %.2f".format(BR, o.value), 20f, bold = true).apply { setPadding(0, dp(6), 0, dp(2)) })
        addView(text("%.1f km".format(BR, o.km) + if (o.minutes > 0) "  •  ${o.minutes} min" else "", 12f, 0xFFB0B8C4.toInt()))
        addView(text(o.netText, 11.5f, bold = true).apply { setPadding(0, dp(6), 0, 0) })
        val radius = Radius.label(c, o)
        if (radius.isNotEmpty()) addView(text(radius, 11f, bold = true).apply { setPadding(0, dp(4), 0, 0) })
        addView(LinearLayout(c).apply {
            setPadding(0, dp(6), 0, 0)
            for ((title, n) in listOf("por km" to o.perKm))
                addView(column().apply {
                    addView(text("R$ %.2f".format(BR, n), 15f, bold = true))
                    addView(text(title, 11f, 0xFFB0B8C4.toInt()))
                }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        addView(text(if (done) "✓ ACEITA" else "ACEITEI ESTA", 11.5f, bold = true).apply {
            gravity = Gravity.CENTER; background = shape(if (done) 0xFF2E7D32.toInt() else 0xFF3A424D.toInt(), 10)
            setPadding(0, dp(9), 0, dp(9)); setOnClickListener { onAccept(o) }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
    }

    private fun params(px: Int, py: Int) = WindowManager.LayoutParams(-2, -2,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START; x = px; y = py
    }

    private fun drag(handle: View, window: View, lp: WindowManager.LayoutParams, tap: () -> Unit) {
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (Math.abs(e.rawX - sx) + Math.abs(e.rawY - sy) > dp(8)) moved = true
                    if (moved) { lp.x = ox + (e.rawX - sx).toInt(); lp.y = oy + (e.rawY - sy).toInt(); wm.updateViewLayout(window, lp) }
                }
                MotionEvent.ACTION_UP -> if (!moved) tap()
            }
            true
        }
    }

    private fun track(v: View, set: (Rect) -> Unit) {
        v.viewTreeObserver.addOnPreDrawListener {
            val l = IntArray(2); v.getLocationOnScreen(l)
            set(Rect(l[0], l[1], l[0] + v.width, l[1] + v.height)); true
        }
    }

    fun remove() { badgeViews.forEach { wm.removeView(it) }; badgeViews.clear(); wm.removeView(cards); wm.removeView(menu) }
}
