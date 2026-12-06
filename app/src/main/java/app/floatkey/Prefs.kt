package app.floatkey

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    const val MIN = 60
    const val MAX = 115
    fun of(c: Context): SharedPreferences = c.getSharedPreferences("floatkey", Context.MODE_PRIVATE)
    fun scale(c: Context): Int = of(c).getInt("scale", 100).coerceIn(MIN, MAX)
    fun setScale(c: Context, v: Int) = of(c).edit().putInt("scale", v.coerceIn(MIN, MAX)).apply()

    /** 0 Alt+Shift, 1 Ctrl+Shift, 2 Win+Space, 3 не отправлять */
    fun langKey(c: Context): Int = of(c).getInt("langkey", 0)
    fun setLangKey(c: Context, v: Int) = of(c).edit().putInt("langkey", v).apply()

    fun root(c: Context): Boolean = of(c).getBoolean("root", false)
    fun setRoot(c: Context, v: Boolean) = of(c).edit().putBoolean("root", v).apply()
}
