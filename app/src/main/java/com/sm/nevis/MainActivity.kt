package com.sm.nevis

import android.Manifest
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Models.look(this)
        setContent { Page() }
    }

    fun bars(dark: Boolean) {
        val clear = android.graphics.Color.TRANSPARENT
        val s = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        enableEdgeToEdge(s, s)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
    }
}

/** What the phone allows now. Read again and again while the page is open, because it changes in other windows. */
private data class Ready(val model: Boolean, val mic: Boolean, val service: Boolean) {
    val all get() = model && mic && service
}

private fun ready(c: Context) = Ready(Models.present(c),
    c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED, NevisService.live != null)

/** Android 13+ keeps accessibility shut for an app that did not come from a store. */
private fun shut(c: Context): Boolean = Build.VERSION.SDK_INT >= 33 && runCatching {
    when (c.getSystemService(AppOpsManager::class.java).unsafeCheckOpRawNoThrow("android:access_restricted_settings", Process.myUid(), c.packageName)) {
        AppOpsManager.MODE_ALLOWED -> false
        AppOpsManager.MODE_DEFAULT -> c.packageManager.getInstallSourceInfo(c.packageName).packageSource in
            listOf(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE, PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
        else -> true
    }
}.getOrDefault(true)

@Composable
private fun Page() {
    val act = LocalContext.current as MainActivity
    var theme by remember { mutableIntStateOf(Prefs.theme) }
    val dark = when (theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    LaunchedEffect(dark) {
        act.bars(dark)
        act.window.setBackgroundDrawable(ColorDrawable((if (dark) DarkInk else LightInk).page.toArgb()))
    }
    var ready by remember { mutableStateOf(ready(act)) }
    val life = LocalLifecycleOwner.current
    LaunchedEffect(life) {
        life.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { ready = ready(act); delay(400) } }
    }
    val ink = moving(if (dark) DarkInk else LightInk)
    CompositionLocalProvider(LocalInk provides ink, LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxSize().background(ink.page).systemBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(top = 10.dp, end = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(Modifier.size(34.dp, 40.dp))
                Spacer(Modifier.width(10.dp))
                Say("نویس", size = 21.sp, weight = 700)
            }
            AnimatedContent(ready.all, Modifier.widthIn(max = 560.dp).fillMaxSize(), transitionSpec = {
                (fadeIn(tween(320, 80)) + slideInVertically(tween(380)) { it / 10 }) togetherWith fadeOut(tween(160)) using SizeTransform(clip = false)
            }, contentAlignment = Alignment.TopCenter, label = "page") { all ->
                if (all) Home(theme, { theme = it; Prefs.theme = it }) else Setup(ready)
            }
        }
    }
}

// --- the first start ------------------------------------------------------------------------------------------------

@Composable
private fun Setup(ready: Ready) {
    val c = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp)) {
        Fetch(ready.model)
        Mic(ready.mic)
        Service(ready.service, remember(ready) { shut(c) })
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Step(n: String, title: String, about: String, done: Boolean, key: @Composable () -> Unit, more: @Composable () -> Unit = {}) {
    val ink = LocalInk.current
    Card(line = animateColorAsState(if (done) ink.accent.copy(alpha = 0.45f) else ink.line, tween(320), label = "step").value) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mark(n, done)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Say(title, size = 16.sp, weight = 700)
                    Say(about, size = 13.sp, color = ink.soft)
                }
                Spacer(Modifier.width(12.dp))
                AnimatedVisibility(!done, enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) { key() }
            }
            AnimatedVisibility(!done, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) { Column { more() } }
        }
    }
}

private fun digits(s: String) = s.map { if (it in '0'..'9') '۰' + (it - '0') else if (it == '.') '٫' else it }.joinToString("")
private fun mega(bytes: Long, places: Int = 0) = digits(String.format(java.util.Locale.ROOT, "%.${places}f", bytes / 1e6))

@Composable
private fun Fetch(done: Boolean) {
    val c = LocalContext.current
    val ink = LocalInk.current
    var s by remember { mutableStateOf(Models.state) }
    DisposableEffect(Unit) { Models.look(c); Models.onChange = { s = Models.state }; s = Models.state; onDispose { Models.onChange = null } }
    val view = LocalView.current
    DisposableEffect(s.running) { view.keepScreenOn = s.running; onDispose { view.keepScreenOn = false } }
    val started = s.done > 0 || s.running
    Step("۱", "مدل فارسی", "${mega(Models.total)} مگابایت، فقط یک بار", done, {
        AnimatedContent(when { s.running -> "ایست"; started -> "ادامه"; else -> "دریافت" }, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "fetch") {
            Key(it, strong = it != "ایست") { if (s.running) Models.pause() else Models.start(c) }
        }
    }) {
        AnimatedVisibility(started, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(Modifier.padding(top = 12.dp)) {
                val f by animateFloatAsState((s.done.toFloat() / Models.total).coerceIn(0f, 1f), tween(400), label = "progress")
                val fill by animateColorAsState(if (s.running) ink.accent else ink.soft, label = "fill")
                Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                    val y = size.height / 2
                    drawLine(ink.well, Offset(y, y), Offset(size.width - y, y), size.height, StrokeCap.Round)
                    if (f > 0f) drawLine(fill, Offset(y, y), Offset(y + (size.width - 2 * y) * f, y), size.height, StrokeCap.Round)
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Say("${mega(s.done, 1)} از ${mega(Models.total)} مگابایت", size = 13.sp, color = ink.soft)
                    Spacer(Modifier.weight(1f))
                    if (s.running && s.speed > 0) Say("${mega(s.speed, 1)} مگابایت در ثانیه", size = 13.sp, color = ink.soft)
                }
            }
        }
        AnimatedVisibility(s.failed != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            var why by remember { mutableStateOf(s.failed) }
            if (s.failed != null) why = s.failed
            Say(when (why) {
                Models.Why.SPACE -> "حافظه گوشی پر است. ۹۰ مگابایت جا لازم است"
                Models.Why.DAMAGED -> "فایل ناقص رسید و پاک شد. دوباره دریافت کنید"
                else -> "اتصال برقرار نشد. دریافت از همین‌جا ادامه پیدا می‌کند"
            }, Modifier.fillMaxWidth().padding(top = 8.dp), size = 13.sp, color = ink.warm)
        }
    }
}

@Composable
private fun Mic(done: Boolean) {
    val act = LocalContext.current as MainActivity
    var refused by rememberSaveable { mutableStateOf(false) }
    var asked by remember { mutableLongStateOf(0L) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // A phone that will not ask again answers at once; a person needs longer.
        refused = !ok && SystemClock.elapsedRealtime() - asked < 400 && !act.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
    }
    Step("۲", "میکروفون", "صدا در گوشی می‌ماند", done, {
        Key(if (refused) "تنظیمات" else "اجازه") { if (refused) info(act) else { asked = SystemClock.elapsedRealtime(); ask.launch(Manifest.permission.RECORD_AUDIO) } }
    })
}

private fun info(c: Context) = c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/** The list of accessibility services, on the row of this app where the phone knows how. */
private fun services(c: Context) {
    val me = ComponentName(c, NevisService::class.java).flattenToString()
    c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra(":settings:fragment_args_key", me)
        .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", me) }))
}

@Composable
private fun Service(done: Boolean, shut: Boolean) {
    val c = LocalContext.current
    val ink = LocalInk.current
    Step("۳", "دسترس‌پذیری", "برای نوشتن در همه برنامه‌ها", done, { Key("روشن کردن") { services(c) } }) {
        AnimatedVisibility(shut, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(ink.well).padding(12.dp), Arrangement.spacedBy(6.dp), Alignment.End) {
                Say("اگر اندروید اجازه نداد", Modifier.fillMaxWidth(), size = 14.sp, weight = 700)
                Say("۱. در فهرست دسترس‌پذیری روی «نویس» بزنید و پیام را ببندید", Modifier.fillMaxWidth(), size = 13.sp)
                Say("۲. در اطلاعات برنامه، سه نقطه بالا و «مجاز کردن تنظیمات محدودشده» را بزنید", Modifier.fillMaxWidth(), size = 13.sp)
                Say("۳. برگردید و «روشن کردن» را دوباره بزنید", Modifier.fillMaxWidth(), size = 13.sp)
                Key("اطلاعات برنامه", Modifier.padding(top = 4.dp), strong = false) { info(c) }
            }
        }
    }
}

// --- the page after that --------------------------------------------------------------------------------------------

@Composable
private fun Home(theme: Int, onTheme: (Int) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp)) {
        Paper()
        Card {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                var always by remember { mutableStateOf(Prefs.always) }
                Pick("نمایش دکمه", listOf("هنگام نوشتن", "همیشه"), if (always) 1 else 0) { always = it == 1; Prefs.always = always }
                var size by remember { mutableIntStateOf(Prefs.size) }
                Pick("اندازه دکمه", listOf("کوچک", "متوسط", "بزرگ"), size) { size = it; Prefs.size = it }
                val waits = listOf(2, 4, 8)
                var silence by remember { mutableIntStateOf(Prefs.silence) }
                Pick("پایان با سکوت", listOf("۲ ثانیه", "۴ ثانیه", "۸ ثانیه"), waits.indexOf(silence).coerceAtLeast(0)) { silence = waits[it]; Prefs.silence = silence }
                Pick("پوسته", listOf("گوشی", "روشن", "تیره"), theme, onTheme)
            }
        }
        Card {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                var marks by remember { mutableStateOf(Prefs.marks) }
                Switch("نقطه و ویرگول", marks) { marks = it; Prefs.marks = it }
                var buzz by remember { mutableStateOf(Prefs.buzz) }
                Switch("لرزش هنگام شروع و پایان", buzz) { buzz = it; Prefs.buzz = it }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Pick(name: String, words: List<String>, chosen: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Say(name, Modifier.weight(1f), size = 14.sp, weight = 500, align = androidx.compose.ui.text.style.TextAlign.Left)
        Choice(words, chosen, Modifier.width(218.dp), onPick)
    }
}

@Composable
private fun Switch(name: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().semantics { toggleableState = if (on) ToggleableState.On else ToggleableState.Off }.press(role = Role.Switch) { onChange(!on) }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Say(name, Modifier.weight(1f), size = 14.sp, weight = 500, align = androidx.compose.ui.text.style.TextAlign.Left)
        Toggle(on)
    }
}

/** A sheet to try the button on: the phone's own text field, with everything it can do. */
@Composable
private fun Paper() {
    val ink = LocalInk.current
    var focus by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf<EditText?>(null) }
    val line by animateColorAsState(if (focus) ink.accent else ink.line, tween(220), label = "paper")
    val wide by animateDpAsState(if (focus) 2.dp else 1.dp, spring(stiffness = Spring.StiffnessMediumLow), label = "paper line")
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxWidth().height(168.dp).clip(shape).background(ink.card).border(wide, line, shape)) {
        AndroidView({ c ->
            EditText(c).apply {
                field = this
                id = R.id.paper
                hint = "اینجا بزنید، بعد دکمه کنار صفحه را بزنید و حرف بزنید"
                typeface = resources.getFont(R.font.vazirmatn)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setLineSpacing(0f, 1.15f)
                gravity = Gravity.TOP or Gravity.RIGHT
                textDirection = View.TEXT_DIRECTION_ANY_RTL
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                background = null
                val d = resources.displayMetrics.density
                setPadding((16 * d).toInt(), (12 * d).toInt(), (16 * d).toInt(), (44 * d).toInt())
                setOnFocusChangeListener { _, on -> focus = on }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable) { full = s.isNotEmpty() }
                })
            }
        }, Modifier.fillMaxSize(), update = {
            it.setTextColor(ink.text.toArgb())
            it.setHintTextColor(ink.soft.toArgb())
            it.highlightColor = ink.accent.copy(alpha = 0.3f).toArgb()
            for (d in listOf(it.textCursorDrawable, it.textSelectHandle, it.textSelectHandleLeft, it.textSelectHandleRight)) d?.setTint(ink.accent.toArgb())
        })
        // The clear key stands on the side that Persian lines end on.
        AnimatedVisibility(full, Modifier.align(Alignment.BottomStart), enter = fadeIn() + scaleIn(initialScale = 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f)) {
            Box(Modifier.padding(8.dp).size(34.dp).semantics { contentDescription = "پاک کردن" }.press { field?.text?.clear() }.clip(CircleShape).background(ink.well), Alignment.Center) {
                Canvas(Modifier.size(11.dp)) {
                    drawLine(ink.text, Offset.Zero, Offset(size.width, size.height), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(ink.text, Offset(size.width, 0f), Offset(0f, size.height), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}
