package app.floatkey

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as LP
import android.widget.ImageView
import android.widget.Toast

class OverlayService : Service(), KeyboardPanel.Host {

    companion object {
        @Volatile var running = false
        @Volatile var panelOpen = false
        private const val BASE_WIDTH_DP = 640f
    }

    private lateinit var wm: WindowManager
    private lateinit var fab: ImageView
    private lateinit var panel: KeyboardPanel
    private lateinit var fabLp: LP
    private lateinit var panelLp: LP
    private var shown = false
    private var lastToast = 0L

    private val d get() = resources.displayMetrics
    private val prefs get() = Prefs.of(this)

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "scale") applyScale()
    }

    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onCreate() {
        super.onCreate()
        running = true
        ImeSwitcher.restore(this) // на случай, если прошлый запуск оборвался с открытой панелью
        startAsForeground()
        wm = getSystemService(WindowManager::class.java)
        panel = KeyboardPanel(this, this)
        try {
            addFab()
        } catch (e: Exception) {
            Toast.makeText(this, "Нет разрешения на показ поверх окон", Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    override fun onDestroy() {
        running = false
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        hidePanel()
        runCatching { wm.removeView(fab) }
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("overlay", "Плавающая кнопка", NotificationManager.IMPORTANCE_MIN)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "overlay")
            .setSmallIcon(R.drawable.ic_keyboard)
            .setContentTitle("Floatkey работает")
            .setContentText("Нажмите, чтобы открыть настройки")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    // ---------- плавающая кнопка ----------

    private fun addFab() {
        val size = (48 * d.density).toInt()
        fab = ImageView(this).apply {
            setImageResource(R.drawable.ic_keyboard)
            val pad = (9 * d.density).toInt()
            setPadding(pad, pad, pad, pad)
            alpha = 0.92f
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF3F5F52.toInt())
            }
        }
        fabLp = LP(size, size, LP.TYPE_APPLICATION_OVERLAY, LP.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("fx", 0).coerceIn(0, d.widthPixels - size)
            y = prefs.getInt("fy", (d.heightPixels * 0.4f).toInt()).coerceIn(0, d.heightPixels - size)
        }
        fab.setOnTouchListener(
            DragTouch(
                this,
                { dx, dy ->
                    fabLp.x = (fabLp.x + dx).coerceIn(0, d.widthPixels - fabLp.width)
                    fabLp.y = (fabLp.y + dy).coerceIn(0, d.heightPixels - fabLp.height)
                    wm.updateViewLayout(fab, fabLp)
                },
                { prefs.edit().putInt("fx", fabLp.x).putInt("fy", fabLp.y).apply() },
                { if (shown) hidePanel() else showPanel() },
            )
        )
        wm.addView(fab, fabLp)
    }

    // ---------- панель клавиатуры ----------

    private fun panelWidth(scale: Int) = minOf((BASE_WIDTH_DP * d.density * scale / 100f).toInt(), d.widthPixels)

    private fun showPanel() {
        val sc = Prefs.scale(this)
        val w = panelWidth(sc)
        panel.build(sc)
        panelLp = LP(w, LP.WRAP_CONTENT, LP.TYPE_APPLICATION_OVERLAY,
            LP.FLAG_NOT_FOCUSABLE or LP.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            x = prefs.getInt("px", (d.widthPixels - w) / 2).coerceIn(0, maxOf(0, d.widthPixels - w))
            y = prefs.getInt("py", (12 * d.density).toInt()).coerceAtLeast(0)
        }
        ImeSwitcher.activate(this)
        wm.addView(panel.view, panelLp)
        shown = true
        panelOpen = true
    }

    private fun hidePanel() {
        if (!shown) return
        panel.stop()
        runCatching { wm.removeView(panel.view) }
        shown = false
        panelOpen = false
        ImeSwitcher.restore(this)
    }

    private fun applyScale() {
        if (!shown) return
        val sc = Prefs.scale(this)
        panel.build(sc)
        panelLp.width = panelWidth(sc)
        panelLp.x = panelLp.x.coerceIn(0, maxOf(0, d.widthPixels - panelLp.width))
        wm.updateViewLayout(panel.view, panelLp)
    }

    // ---------- KeyboardPanel.Host ----------

    override fun close() = hidePanel()

    override fun drag(dx: Int, dy: Int) {
        panelLp.x = (panelLp.x + dx).coerceIn(0, maxOf(0, d.widthPixels - panelLp.width))
        panelLp.y = (panelLp.y - dy).coerceIn(0, maxOf(0, d.heightPixels - 120))
        wm.updateViewLayout(panel.view, panelLp)
    }

    override fun dragEnd() {
        prefs.edit().putInt("px", panelLp.x).putInt("py", panelLp.y).apply()
    }

    override fun noInput() {
        val t = SystemClock.uptimeMillis()
        if (t - lastToast < 4000) return
        lastToast = t
        val msg = if (KeyboardIme.instance == null) "Floatkey не подключён: настройте автопереключение в приложении"
        else "Откройте клавиатуру в самом приложении (в Moonlight — через его меню)"
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
