package com.example.attendance

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

const val SERVER_PORT = 8080
const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        App()
                    }
                }
            }
        }
    }
}

@Composable
fun App() {
    var mode by rememberSaveable { mutableStateOf("") }

    // اطلاعات کلاس تا وقتی اپ بازه نگه داشته میشه، حتی اگه از صفحه‌ی استاد بیای بیرون
    val course = remember { CourseState() }

    BackHandler(enabled = mode != "") { mode = "" }

    when (mode) {
        "student" -> StudentScreen()
        "professor" -> ProfessorScreen(course)
        else -> ModeScreen { mode = it }
    }
}

// ───────────────────────── انتخاب نقش ─────────────────────────

@Composable
fun ModeScreen(onPick: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("سامانه حضور و غیاب", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(32.dp))
        Button(onClick = { onPick("student") }, modifier = Modifier.fillMaxWidth()) {
            Text("من دانشجو هستم")
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = { onPick("professor") }, modifier = Modifier.fillMaxWidth()) {
            Text("من استاد هستم")
        }
    }
}

// ───────────────────────── صفحه‌ی دانشجو ─────────────────────────

@Composable
fun StudentScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var host by rememberSaveable { mutableStateOf("192.168.43.1") }
    var studentId by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var result by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    // شناسه‌ی یکتای گوشی
    val deviceId = remember {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("ثبت حضور دانشجو", style = MaterialTheme.typography.headlineSmall)
        Text("اول به هات‌اسپات استاد وصل شو، بعد اطلاعاتت رو وارد کن.")

        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            label = { Text("آدرس استاد (IP)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = studentId,
            onValueChange = { studentId = it },
            label = { Text("شماره دانشجویی") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("نام و نام خانوادگی") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = {
                loading = true
                result = ""
                scope.launch {
                    result = sendAttendance(host.trim(), studentId.trim(), name.trim(), deviceId)
                    loading = false
                }
            },
            enabled = !loading && host.isNotBlank() && studentId.isNotBlank() && name.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (loading) "در حال ارسال..." else "ثبت حضور")
        }

        if (result.isNotEmpty()) {
            Text(result, style = MaterialTheme.typography.titleMedium)
        }
    }
}

suspend fun sendAttendance(
    host: String,
    studentId: String,
    name: String,
    deviceId: String
): String = withContext(Dispatchers.IO) {
    try {
        val conn = URL("http://$host:$SERVER_PORT/attend").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")

        val body = JSONObject()
            .put("studentId", studentId)
            .put("name", name)
            .put("deviceId", deviceId)
            .toString()
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        val text = stream.bufferedReader().use { it.readText() }
        JSONObject(text).optString("message", "پاسخ نامشخص از سرور")
    } catch (e: Exception) {
        "اتصال برقرار نشد. مطمئن شو به هات‌اسپات استاد وصلی و آدرس درسته."
    }
}

// ───────────────────────── صفحه‌ی استاد ─────────────────────────

@Composable
fun ProfessorScreen(course: CourseState) {
    val context = LocalContext.current
    var error by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val ip = remember { getLocalIp() }

    val server = remember {
        AttendanceServer(SERVER_PORT) { id, name, deviceId -> course.register(id, name, deviceId) }
    }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true // صفحه خاموش نشه تا سرور قطع نشه
        try {
            server.start()
        } catch (e: Exception) {
            error = "سرور راه‌اندازی نشد: ${e.message}"
        }
        onDispose {
            view.keepScreenOn = false
            server.stop()
            course.openSession = -1
        }
    }

    // انتخاب فایل اکسل برای ایمپورت
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            message = try {
                val rows = (context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("فایل باز نشد")).use { Xlsx.read(it) }
                course.importRows(rows)
                "ایمپورت شد: ${course.students.size} دانشجو، ${course.sessions.size} جلسه"
            } catch (e: Exception) {
                "خواندن فایل ناموفق بود: ${e.message}"
            }
        }
    }

    // انتخاب محل ذخیره‌ی فایل خروجی
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX_MIME)) { uri ->
        if (uri != null) {
            message = try {
                (context.contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("فایل باز نشد")).use { Xlsx.write(it, course.exportRows()) }
                "فایل اکسل ذخیره شد ✓"
            } catch (e: Exception) {
                "ذخیره‌ی فایل ناموفق بود: ${e.message}"
            }
        }
    }

    val sel = course.selected
    val isOpen = course.openSession == sel

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("پنل استاد", style = MaterialTheme.typography.headlineSmall)
        Text("هات‌اسپات رو روشن کن و این آدرس رو به دانشجوها بگو: $ip", style = MaterialTheme.typography.bodyMedium)

        if (error.isNotEmpty()) {
            Text(error, color = MaterialTheme.colorScheme.error)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) { Text("ایمپورت اکسل") }
            OutlinedButton(onClick = { exportLauncher.launch("attendance.xlsx") }) { Text("خروجی اکسل") }
        }
        if (message.isNotEmpty()) {
            Text(message, style = MaterialTheme.typography.bodySmall)
        }

        HorizontalDivider()

        // انتخاب جلسه
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(course.sessions.size) { i ->
                val label = course.sessions[i] + if (course.openSession == i) " ●" else ""
                if (i == sel) {
                    Button(onClick = { course.selected = i }) { Text(label) }
                } else {
                    OutlinedButton(onClick = { course.selected = i }) { Text(label) }
                }
            }
            item {
                OutlinedButton(onClick = { course.addSession() }) { Text("+ جلسه جدید") }
            }
        }

        // ثبت آنلاین برای جلسه‌ی انتخاب‌شده
        Button(
            onClick = { course.openSession = if (isOpen) -1 else sel },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isOpen) "توقف ثبت آنلاین این جلسه" else "شروع ثبت آنلاین برای این جلسه")
        }
        if (course.openSession >= 0 && !isOpen) {
            Text(
                "ثبت آنلاین الان برای «${course.sessions[course.openSession]}» فعاله.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        Text(
            "حاضرین ${course.sessions[sel]}: ${course.presentCount(sel)} از ${course.students.size}",
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            "برای تغییر حضور هر دانشجو، تیکش رو بزن یا بردار.",
            style = MaterialTheme.typography.bodySmall
        )

        if (course.students.isEmpty()) {
            Text("هنوز لیستی وجود نداره. اکسل ایمپورت کن، یا ثبت آنلاین رو شروع کن تا دانشجوها خودشون اضافه بشن.")
        }

        // لیست دانشجوها با تیک حضور (برای هر جلسه‌ای قابل ویرایشه)
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(course.students.size) { idx ->
                val st = course.students[idx]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = course.isPresent(st.id, sel),
                        onCheckedChange = { course.setPresent(st.id, sel, it) }
                    )
                    Text("${st.name} (${st.id})")
                }
            }
        }
    }
}

/** آدرس IP گوشی استاد روی شبکه‌ی هات‌اسپات/وای‌فای */
fun getLocalIp(): String {
    try {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "نامشخص"
        for (ni in interfaces) {
            if (!ni.isUp || ni.isLoopback) continue
            val n = ni.name.lowercase()
            if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("dummy")) continue
            for (addr in ni.inetAddresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    return addr.hostAddress ?: continue
                }
            }
        }
    } catch (e: Exception) {
        // ignore
    }
    return "نامشخص (هات‌اسپات روشنه؟)"
}
