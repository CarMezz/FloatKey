package app.floatkey

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Подключает Floatkey как метод ввода только пока открыта панель,
 * затем возвращает прежнюю клавиатуру. Нужно разрешение WRITE_SECURE_SETTINGS
 * (выдаётся один раз через adb или root).
 */
object ImeSwitcher {
    private const val PREV = "prev_ime"

    private fun ours(c: Context) = ComponentName(c, KeyboardIme::class.java).flattenToShortString()
    private fun current(c: Context) =
        Settings.Secure.getString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)

    fun canWrite(c: Context) =
        c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun activate(c: Context): Boolean {
        if (!canWrite(c)) return false
        val us = ours(c)
        val now = current(c)
        if (now == us) return true
        return try {
            val cr = c.contentResolver
            // Запоминаем прежнюю клавиатуру до переключения (commit — чтобы точно записалось).
            Prefs.of(c).edit().putString(PREV, now).commit()
            val enabled = Settings.Secure.getString(cr, Settings.Secure.ENABLED_INPUT_METHODS).orEmpty()
            if (enabled.split(':').none { it.substringBefore(';') == us }) {
                Settings.Secure.putString(
                    cr, Settings.Secure.ENABLED_INPUT_METHODS, if (enabled.isEmpty()) us else "$enabled:$us"
                )
            }
            Settings.Secure.putString(cr, Settings.Secure.DEFAULT_INPUT_METHOD, us)
        } catch (e: SecurityException) {
            false
        }
    }

    fun restore(c: Context) {
        val prev = Prefs.of(c).getString(PREV, null) ?: return
        try {
            if (canWrite(c) && current(c) == ours(c)) {
                Settings.Secure.putString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, prev)
            }
        } catch (e: SecurityException) {
            return
        }
        Prefs.of(c).edit().remove(PREV).apply()
    }
}
