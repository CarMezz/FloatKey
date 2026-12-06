package app.floatkey

import android.inputmethodservice.InputMethodService
import android.view.KeyEvent

/**
 * Невидимый метод ввода: сам ничего не рисует, только держит InputConnection
 * активного приложения, через который панель отправляет клавиши.
 */
class KeyboardIme : InputMethodService() {
    override fun onCreate() { super.onCreate(); instance = this }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }
    override fun onEvaluateInputViewShown() = false

    companion object {
        @Volatile var instance: KeyboardIme? = null
        fun connected(): Boolean = instance?.currentInputConnection != null
        fun send(e: KeyEvent): Boolean = instance?.currentInputConnection?.sendKeyEvent(e) ?: false
    }
}
