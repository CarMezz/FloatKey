package app.floatkey

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot
import kotlin.math.roundToInt

class KeyboardPanel(private val ctx: Context, private val host: Host) {

    interface Host {
        fun close()
        fun drag(dx: Int, dy: Int)
        fun dragEnd()
        fun noInput()
    }

    private class K(
        val label: String, val code: Int, val w: Float = 1f, val mod: Int = 0, val ru: String? = null,
    ) {
        var t0 = 0L
        var n = 0
        var meta = 0
        var mods: List<K> = emptyList()
        var rep: Runnable? = null
        var view: TextView? = null
    }

    val view = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

    private val h = Handler(Looper.getMainLooper())
    private val latched = mutableSetOf<K>()
    private val held = mutableSetOf<K>()
    private val all = mutableListOf<K>()
    private var s = 1f
    private var ru = false
    private var dot: TextView? = null

    private companion object {
        const val LANG = -1000
        val PANEL = 0xF01E2220.toInt()
        val KEY = 0xFF353A37.toInt()
        val PRESSED = 0xFF565E57.toInt()
        val ACCENT = 0xFF5E8873.toInt()
        val TEXT = 0xFFE6E8E3.toInt()
        val DIM = 0xFF9AA09A.toInt()
        val OK = 0xFF7FB89C.toInt()
        val WARN = 0xFFD0A85C.toInt()
        val BAD = 0xFFB5645A.toInt()
    }

    private fun px(dp: Float) = (dp * s * ctx.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun shape(color: Int, r: Float) = GradientDrawable().apply { setColor(color); cornerRadius = r }

    private fun code(c: Char): Int = when (c) {
        in 'a'..'z' -> KeyEvent.KEYCODE_A + (c - 'a')
        in '0'..'9' -> KeyEvent.KEYCODE_0 + (c - '0')
        '`' -> KeyEvent.KEYCODE_GRAVE
        '-' -> KeyEvent.KEYCODE_MINUS
        '=' -> KeyEvent.KEYCODE_EQUALS
        '[' -> KeyEvent.KEYCODE_LEFT_BRACKET
        ']' -> KeyEvent.KEYCODE_RIGHT_BRACKET
        '\\' -> KeyEvent.KEYCODE_BACKSLASH
        ';' -> KeyEvent.KEYCODE_SEMICOLON
        '\'' -> KeyEvent.KEYCODE_APOSTROPHE
        ',' -> KeyEvent.KEYCODE_COMMA
        '.' -> KeyEvent.KEYCODE_PERIOD
        '/' -> KeyEvent.KEYCODE_SLASH
        else -> KeyEvent.KEYCODE_UNKNOWN
    }

    // en и ru — одинаковой длины: кнопки те же, меняются только подписи.
    private fun ks(en: String, ru: String = en) =
        en.indices.map { K(en[it].uppercase(), code(en[it]), ru = ru[it].uppercase()) }

    private fun labelOf(k: K) = when {
        k.code == LANG -> if (ru) "RU" else "EN"
        ru && k.ru != null -> k.ru
        else -> k.label
    }

    // Каждый ряд в сумме даёт 15 единиц ширины.
    private fun rows(): List<List<K>> {
        val shift = { w: Float -> K("Shift", KeyEvent.KEYCODE_SHIFT_LEFT, w, KeyEvent.META_SHIFT_ON) }
        return listOf(
            listOf(K("Esc", KeyEvent.KEYCODE_ESCAPE)) +
                (0 until 12).map { K("F${it + 1}", KeyEvent.KEYCODE_F1 + it) } +
                K("Del", KeyEvent.KEYCODE_FORWARD_DEL, 2f),
            ks("`1234567890-=", "ё1234567890-=") + K("Bksp", KeyEvent.KEYCODE_DEL, 2f),
            listOf(K("Tab", KeyEvent.KEYCODE_TAB, 1.5f)) + ks("qwertyuiop[]", "йцукенгшщзхъ") +
                K("\\", KeyEvent.KEYCODE_BACKSLASH, 1.5f),
            listOf(K("Caps", KeyEvent.KEYCODE_CAPS_LOCK, 1.8f)) + ks("asdfghjkl;'", "фывапролджэ") +
                K("Enter", KeyEvent.KEYCODE_ENTER, 2.2f),
            listOf(shift(2.3f)) + ks("zxcvbnm,./", "ячсмитьбю.") + shift(2.7f),
            listOf(
                K("Ctrl", KeyEvent.KEYCODE_CTRL_LEFT, 1.3f, KeyEvent.META_CTRL_ON),
                K("Win", KeyEvent.KEYCODE_META_LEFT, 1.3f, KeyEvent.META_META_ON),
                K("Alt", KeyEvent.KEYCODE_ALT_LEFT, 1.3f, KeyEvent.META_ALT_ON),
                K("EN", LANG, 1.3f),
                K("", KeyEvent.KEYCODE_SPACE, 5.8f),
                K("←", KeyEvent.KEYCODE_DPAD_LEFT),
                K("↓", KeyEvent.KEYCODE_DPAD_DOWN),
                K("↑", KeyEvent.KEYCODE_DPAD_UP),
                K("→", KeyEvent.KEYCODE_DPAD_RIGHT),
            ),
        )
    }

    fun build(scale: Int) {
        s = scale / 100f
        releaseAll()
        latched.clear()
        all.clear()
        view.removeAllViews()
        view.setPadding(px(4f), px(2f), px(4f), px(4f))
        view.background = shape(PANEL, px(10f).toFloat())
        view.addView(bar(scale))
        for (r in rows()) {
            all.addAll(r)
            val row = LinearLayout(ctx)
            r.forEach { row.addView(keyView(it)) }
            view.addView(row)
        }
        h.removeCallbacks(poll)
        poll.run()
    }

    /** Вызывать при скрытии панели. */
    fun stop() {
        h.removeCallbacks(poll)
        releaseAll()
    }

    // Точка-индикатор: зелёная — приложение принимает ввод, жёлтая — запасной root, красная — некуда слать.
    private val poll = object : Runnable {
        override fun run() {
            dot?.setTextColor(
                when {
                    KeyboardIme.connected() -> OK
                    Prefs.root(ctx) -> WARN
                    else -> BAD
                }
            )
            h.postDelayed(this, 1000)
        }
    }

    private fun bar(scale: Int): View = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        val dotView = TextView(ctx).apply {
            text = "●"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(9f).toFloat())
            setPadding(px(6f), 0, px(4f), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(28f))
        }
        dot = dotView
        val title = TextView(ctx).apply {
            text = "Floatkey  $scale%"
            setTextColor(DIM)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(11f).toFloat())
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, px(28f), 1f)
            setOnTouchListener(DragTouch(ctx, host::drag, host::dragEnd))
        }
        addView(dotView)
        addView(title)
        addView(btn("−") { Prefs.setScale(ctx, Prefs.scale(ctx) - 5) })
        addView(btn("+") { Prefs.setScale(ctx, Prefs.scale(ctx) + 5) })
        addView(btn("×") { host.close() })
    }

    private fun btn(t: String, f: () -> Unit) = TextView(ctx).apply {
        text = t
        gravity = Gravity.CENTER
        setTextColor(TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(16f).toFloat())
        layoutParams = LinearLayout.LayoutParams(px(30f), px(28f))
        setOnClickListener { f() }
    }

    private fun keyView(k: K) = TextView(ctx).apply {
        text = labelOf(k)
        gravity = Gravity.CENTER
        maxLines = 1
        setTextColor(TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(12.5f).toFloat())
        layoutParams = LinearLayout.LayoutParams(0, px(38f), k.w).apply {
            setMargins(px(1.5f), px(1.5f), px(1.5f), px(1.5f))
        }
        k.view = this
        paint(k, false)
        setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> when {
                    k.code == LANG -> { switchLang(); paint(k, true) }
                    k.mod != 0 -> toggle(k)
                    else -> { down(k); paint(k, true) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { up(k); paint(k, false) }
            }
            true
        }
    }

    private fun paint(k: K, pressed: Boolean) {
        val c = when {
            pressed -> PRESSED
            k in latched -> ACCENT
            else -> KEY
        }
        k.view?.background = shape(c, px(5f).toFloat())
    }

    private fun toggle(k: K) {
        if (!latched.remove(k)) latched.add(k)
        paint(k, false)
    }

    // ---------- язык ----------

    private fun switchLang() {
        ru = !ru
        all.forEach { it.view?.text = labelOf(it) }
        when (Prefs.langKey(ctx)) {
            0 -> chord(listOf(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_SHIFT_LEFT))
            1 -> chord(listOf(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_SHIFT_LEFT))
            2 -> chord(listOf(KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_SPACE))
        }
    }

    private fun metaOf(c: Int) = when (c) {
        KeyEvent.KEYCODE_SHIFT_LEFT -> KeyEvent.META_SHIFT_ON
        KeyEvent.KEYCODE_CTRL_LEFT -> KeyEvent.META_CTRL_ON
        KeyEvent.KEYCODE_ALT_LEFT -> KeyEvent.META_ALT_ON
        KeyEvent.KEYCODE_META_LEFT -> KeyEvent.META_META_ON
        else -> 0
    }

    /** Нажать сочетание: все вниз по порядку, затем все вверх в обратном. */
    private fun chord(codes: List<Int>) {
        if (!KeyboardIme.connected()) {
            if (Prefs.root(ctx)) RootInput.press(codes) else host.noInput()
            return
        }
        val t0 = SystemClock.uptimeMillis()
        var meta = 0
        codes.forEach {
            meta = meta or metaOf(it)
            KeyboardIme.send(KeyEvent(t0, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, it, 0, meta))
        }
        codes.asReversed().forEach {
            KeyboardIme.send(KeyEvent(t0, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, it, 0, meta))
            meta = meta and metaOf(it).inv()
        }
    }

    // ---------- нажатия ----------

    private fun down(k: K) {
        val m = latched.toList()
        latched.clear()
        m.forEach { paint(it, false) }
        if (!KeyboardIme.connected()) {
            if (Prefs.root(ctx)) RootInput.press(m.map { it.code } + k.code) else host.noInput()
            return
        }
        k.mods = m
        k.meta = m.fold(0) { a, x -> a or x.mod }
        k.t0 = SystemClock.uptimeMillis()
        k.n = 0
        var ok = true
        m.forEach { ok = send(k, KeyEvent.ACTION_DOWN, it.code, 0) && ok }
        ok = send(k, KeyEvent.ACTION_DOWN, k.code, 0) && ok
        if (!ok) host.noInput()
        held.add(k)
        val r = object : Runnable {
            override fun run() {
                send(k, KeyEvent.ACTION_DOWN, k.code, ++k.n)
                h.postDelayed(this, 45)
            }
        }
        k.rep = r
        h.postDelayed(r, 380)
    }

    private fun up(k: K) {
        if (!held.remove(k)) return
        k.rep?.let { h.removeCallbacks(it) }
        k.rep = null
        send(k, KeyEvent.ACTION_UP, k.code, 0)
        k.mods.asReversed().forEach { send(k, KeyEvent.ACTION_UP, it.code, 0) }
    }

    fun releaseAll() = held.toList().forEach { up(it) }

    private fun send(k: K, action: Int, code: Int, rep: Int) =
        KeyboardIme.send(KeyEvent(k.t0, SystemClock.uptimeMillis(), action, code, rep, k.meta))
}

/** Перетаскивание с различием «тап / перенос». */
class DragTouch(
    ctx: Context,
    private val onMove: (Int, Int) -> Unit,
    private val onEnd: () -> Unit,
    private val onTap: (() -> Unit)? = null,
) : View.OnTouchListener {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var lx = 0f
    private var ly = 0f
    private var moved = false

    override fun onTouch(v: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lx = e.rawX; ly = e.rawY; moved = false }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - lx
                val dy = e.rawY - ly
                if (!moved && hypot(dx, dy) < slop) return true
                moved = true
                lx = e.rawX
                ly = e.rawY
                onMove(dx.roundToInt(), dy.roundToInt())
            }
            MotionEvent.ACTION_UP -> if (moved) onEnd() else onTap?.invoke()
        }
        return true
    }
}
