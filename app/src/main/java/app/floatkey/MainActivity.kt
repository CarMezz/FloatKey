package app.floatkey

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private var tick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { Home(tick) } }
    }

    override fun onResume() {
        super.onResume()
        if (!OverlayService.panelOpen) ImeSwitcher.restore(this)
        tick++ // перечитать статусы после возврата из системных настроек
    }
}

private fun overlaySettings(c: Context) =
    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}"))

private fun imeEnabled(c: Context) =
    c.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == c.packageName }

private fun imeSelected(c: Context) =
    Settings.Secure.getString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        ?.startsWith(c.packageName + "/") == true

@Composable
private fun Home(tick: Int) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val canDraw = remember(tick) { Settings.canDrawOverlays(ctx) }
    val enabled = remember(tick) { imeEnabled(ctx) }
    val selected = remember(tick) { imeSelected(ctx) }
    var bump by remember { mutableIntStateOf(0) }
    val canWrite = remember(tick, bump) { ImeSwitcher.canWrite(ctx) }
    var running by remember(tick) { mutableStateOf(OverlayService.running) }
    var scale by remember { mutableIntStateOf(Prefs.scale(ctx)) }
    var langKey by remember { mutableIntStateOf(Prefs.langKey(ctx)) }
    var root by remember { mutableStateOf(Prefs.root(ctx)) }

    Column(
        Modifier.fillMaxSize().background(c.background).systemBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(R.drawable.ic_keyboard), null,
                Modifier.size(44.dp).background(Color(0xFF3F5F52), RoundedCornerShape(11.dp)).padding(7.dp)
            )
            Spacer(Modifier.width(14.dp))
            Text("Floatkey", fontSize = 26.sp, fontWeight = FontWeight.Medium, color = c.onBackground)
        }
        Spacer(Modifier.height(12.dp))
        Spacer(Modifier.height(6.dp))
        Text(
            "Плавающая кнопка, которая открывает клавиатуру поверх эмулятора или облачного ПК.",
            fontSize = 14.sp, lineHeight = 20.sp, color = c.onSurfaceVariant
        )

        Label("Подготовка")
        Step("Показ поверх других окон", "Нужно для кнопки и панели", canDraw, "Разрешить") {
            ctx.startActivity(overlaySettings(ctx))
        }
        Step("Автопереключение клавиатуры", "Обычная клавиатура остаётся: Floatkey подключается, пока открыта панель", canWrite, "Через root") {
            Thread {
                runCatching {
                    ProcessBuilder("su", "-c", "pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS")
                        .start().waitFor()
                }
                bump++
            }.start()
        }
        if (!canWrite) {
            val cmd = "adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS"
            Text(
                "Без root один раз выполните команду через ADB:", fontSize = 13.sp, color = c.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp)
            )
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    cmd, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace,
                    color = c.onBackground, modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    ctx.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("cmd", cmd))
                }) { Text("Копировать") }
            }
            Text(
                "Или без автопереключения, вручную:", fontSize = 13.sp, color = c.onSurfaceVariant,
                modifier = Modifier.padding(top = 14.dp)
            )
            Step("Метод ввода включён", "Через него клавиши попадают в приложение", enabled, "Включить") {
                ctx.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
            Step("Метод ввода выбран", "Заменит обычную клавиатуру системы", selected, "Выбрать") {
                ctx.getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            }
        }

        Label("Кнопка")
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Плавающая кнопка", fontSize = 16.sp, color = c.onBackground)
                Text(
                    if (running) "Включена. Её можно перетащить." else "Выключена",
                    fontSize = 13.sp, color = c.onSurfaceVariant
                )
            }
            Switch(checked = running, onCheckedChange = { on ->
                val svc = Intent(ctx, OverlayService::class.java)
                if (on && !canDraw) {
                    ctx.startActivity(overlaySettings(ctx))
                } else {
                    if (on) ContextCompat.startForegroundService(ctx, svc) else ctx.stopService(svc)
                    running = on
                }
            })
        }
        HorizontalDivider(color = c.outlineVariant)

        Label("Размер клавиатуры")
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text("$scale%", fontSize = 34.sp, fontWeight = FontWeight.Light, color = c.onBackground)
            Spacer(Modifier.weight(1f))
            Text(
                "ширина ≈ ${640 * scale / 100} dp", fontSize = 13.sp, color = c.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }
        Slider(
            value = scale.toFloat(),
            onValueChange = { scale = it.roundToInt(); Prefs.setScale(ctx, scale) },
            valueRange = Prefs.MIN.toFloat()..Prefs.MAX.toFloat(),
            steps = 10,
        )
        Row(Modifier.fillMaxWidth()) {
            Text("60%", fontSize = 12.sp, color = c.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text("115%", fontSize = 12.sp, color = c.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Размер меняется сразу. Его можно менять и на самой клавиатуре кнопками − и +.",
            fontSize = 13.sp, lineHeight = 18.sp, color = c.onSurfaceVariant
        )

        Label("Переключение языка")
        Text(
            "Раскладку выбирает сам ПК. Кнопка EN/RU на клавиатуре меняет подписи и отправляет на ПК сочетание:",
            fontSize = 13.sp, lineHeight = 18.sp, color = c.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
        )
        listOf("Alt + Shift", "Ctrl + Shift", "Win + Пробел", "Не отправлять").forEachIndexed { i, t ->
            Row(
                Modifier.fillMaxWidth().clickable { langKey = i; Prefs.setLangKey(ctx, i) }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = langKey == i, onClick = { langKey = i; Prefs.setLangKey(ctx, i) })
                Text(t, fontSize = 16.sp, color = c.onBackground)
            }
        }

        Label("Отправка клавиш")
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Запасной способ через root", fontSize = 16.sp, color = c.onBackground)
                Text(
                    "Если приложение не принимает ввод от метода ввода. Нужен доступ su; удержание клавиш не работает.",
                    fontSize = 13.sp, lineHeight = 18.sp, color = c.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = root, onCheckedChange = { root = it; Prefs.setRoot(ctx, it) })
        }
        HorizontalDivider(color = c.outlineVariant)
        Spacer(Modifier.height(12.dp))
        Text(
            "Точка в заголовке панели: зелёная — приложение принимает ввод, жёлтая — работает root, красная — клавиши некуда отправлять. В Moonlight один раз откройте клавиатуру из его меню, после этого точка позеленеет.",
            fontSize = 13.sp, lineHeight = 18.sp, color = c.onSurfaceVariant
        )
    }
}

@Composable
private fun Label(t: String) {
    Spacer(Modifier.height(32.dp))
    Text(t, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun Step(title: String, hint: String, done: Boolean, action: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = c.onBackground)
            Text(
                if (done) "Готово" else hint, fontSize = 13.sp,
                color = if (done) c.primary else c.onSurfaceVariant
            )
        }
        if (!done) TextButton(onClick) { Text(action) }
    }
    HorizontalDivider(color = c.outlineVariant)
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFF8DB8A4), onPrimary = Color(0xFF10201A),
        background = Color(0xFF161917), surface = Color(0xFF161917),
        onBackground = Color(0xFFE4E6E1), onSurface = Color(0xFFE4E6E1),
        onSurfaceVariant = Color(0xFF9AA09A), outlineVariant = Color(0xFF2C312E),
    ) else lightColorScheme(
        primary = Color(0xFF4F7A68), onPrimary = Color.White,
        background = Color(0xFFF6F4EF), surface = Color(0xFFF6F4EF),
        onBackground = Color(0xFF1F2420), onSurface = Color(0xFF1F2420),
        onSurfaceVariant = Color(0xFF6B716B), outlineVariant = Color(0xFFDAD8D0),
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
