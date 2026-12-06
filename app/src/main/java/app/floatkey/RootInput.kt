package app.floatkey

import android.os.Build
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Запасной способ: нажатия через `su -c input ...`. Только «тап», без удержания. */
object RootInput {
    private val ex = Executors.newSingleThreadExecutor()
    private val queued = AtomicInteger(0)
    private var proc: Process? = null

    fun press(codes: List<Int>) {
        if (queued.get() >= 4) return
        val cmd = if (codes.size > 1 && Build.VERSION.SDK_INT >= 31)
            "input keycombination ${codes.joinToString(" ")}"
        else "input keyevent ${codes.last()}"
        queued.incrementAndGet()
        ex.execute {
            try {
                val p = proc?.takeIf { it.isAlive }
                    ?: ProcessBuilder("su").redirectErrorStream(true).start().also { proc = it }
                p.outputStream.write("$cmd >/dev/null 2>&1\n".toByteArray())
                p.outputStream.flush()
            } catch (e: Exception) {
                proc = null
            } finally {
                queued.decrementAndGet()
            }
        }
    }
}
