package ai.ollie.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

private val Cream = Color(0xFFFDFBF7)
private val Sky = Color(0xFF38BDF8)
private val DeepBlue = Color(0xFF2563EB)
private val Ink = Color(0xFF263744)
private val Muted = Color(0xFF6F7E85)
private val Mint = Color(0xFFE8F7EE)
private val SoftBlue = Color(0xFFEAF7FD)
private val Lavender = Color(0xFFF1EDFB)
private val CardBorder = Color(0xFFE7E2D8)
private const val PREFS = "ollie_preferences"
private const val KEY_BACKEND = "backend_url"
private const val KEY_ACTIVITY = "activity_log"

class MainActivity : ComponentActivity() {
    private var refreshOnResume: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Cream.toArgb()
        window.navigationBarColor = Cream.toArgb()
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Sky, background = Cream, surface = Color.White, onPrimary = Ink, onBackground = Ink, onSurface = Ink)) {
                OllieApp(onRefresh = { refreshOnResume = it })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshOnResume?.invoke()
    }
}

@Composable
private fun OllieApp(onRefresh: ((() -> Unit) -> Unit)) {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var tab by remember { mutableStateOf(0) }
    var baseUrl by remember { mutableStateOf(prefs.getString(KEY_BACKEND, BuildConfig.BACKEND_BASE_URL)?.trimEnd('/') ?: BuildConfig.BACKEND_BASE_URL) }
    val language = "unknown"
    var permissionsRevision by remember { mutableStateOf(0) }
    var overlayRunning by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Ollie is ready when you are.") }
    val activityLog = remember { mutableStateListOf<String>().apply { addAll(prefs.getString(KEY_ACTIVITY, "")?.lines()?.filter(String::isNotBlank).orEmpty().take(5)) } }
    val documentResult = remember { mutableStateOf<JSONObject?>(null) }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionsRevision++
        if (granted) status = "Microphone ready. Wake Ollie when you want help."
    }
    val documentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) uploadDocument(context, baseUrl, language.takeUnless { it == "unknown" } ?: "hi-IN", uri, { busy = it }, { status = it }, { result ->
            documentResult.value = result
        })
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) {
            val bytes = ByteArrayOutputStream().use { output -> bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output); output.toByteArray() }
            busy = true
            BackendClient.document(baseUrl, "ollie-camera-scan.jpg", "image/jpeg", bytes, language.takeUnless { it == "unknown" } ?: "hi-IN") { result ->
                busy = false
                result.onSuccess { response -> documentResult.value = response; status = "Bill scanned and explained." }
                    .onFailure { status = it.message ?: "The document could not be read." }
            }
        }
    }

    fun refresh() {
        permissionsRevision++
        overlayRunning = FloatingMascotOverlayService.isRunning
        activityLog.clear()
        activityLog.addAll(prefs.getString(KEY_ACTIVITY, "")?.lines()?.filter(String::isNotBlank).orEmpty().take(5))
    }
    onRefresh(::refresh)

    Scaffold(
        containerColor = Cream,
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("Home") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Default.Description, null) }, label = { Text("Bills & forms") })
            }
        },
    ) { inset ->
        if (tab == 0) {
            HomeScreen(
                modifier = Modifier.padding(inset),
                permissionsRevision = permissionsRevision,
                language = language,
                baseUrl = baseUrl,
                onBaseUrl = { baseUrl = it; prefs.edit().putString(KEY_BACKEND, it.trimEnd('/')).apply() },
                overlayRunning = overlayRunning,
                onWake = {
                    val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (!hasMic) micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    else if (!Settings.canDrawOverlays(context)) activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                    else {
                        val intent = Intent(context, FloatingMascotOverlayService::class.java).setAction(FloatingMascotOverlayService.ACTION_START).putExtra(FloatingMascotOverlayService.EXTRA_LANGUAGE, language).putExtra(FloatingMascotOverlayService.EXTRA_BASE_URL, baseUrl)
                        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
                        overlayRunning = true
                    }
                },
                onSleep = { context.stopService(Intent(context, FloatingMascotOverlayService::class.java)); overlayRunning = false },
                onMic = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                onOverlaySettings = { activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) },
                onAccessibilitySettings = { activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onTestConnection = {
                    busy = true
                    BackendClient.health(baseUrl.trimEnd('/')) { health ->
                        health.onSuccess { result ->
                            if (result.optString("status") != "ok") {
                                busy = false
                                status = "Backend replied, but Ollie could not verify its health."
                            } else BackendClient.synthesize(baseUrl.trimEnd('/'), "नमस्ते, मैं ओली हूँ।", "hi-IN") { audio ->
                                busy = false
                                audio.onSuccess { playWav(context, it); status = "Sarvam is connected. Ollie just said hello." }
                                    .onFailure { status = it.message ?: "Could not play the Bulbul greeting." }
                            }
                        }.onFailure { busy = false; status = it.message ?: "Backend connection failed." }
                    }
                },
                busy = busy,
                status = status,
                activityLog = activityLog,
            )
        } else {
            BillsScreen(
                modifier = Modifier.padding(inset),
                language = language.takeUnless { it == "unknown" } ?: "hi-IN",
                result = documentResult.value,
                busy = busy,
                status = status,
                onCamera = { cameraLauncher.launch(null) },
                onUpload = { documentLauncher.launch(arrayOf("application/pdf", "image/png", "image/jpeg")) },
                onListen = { text ->
                    busy = true
                    BackendClient.synthesize(baseUrl.trimEnd('/'), text, language.takeUnless { it == "unknown" } ?: "hi-IN") { audio ->
                        busy = false
                        audio.onSuccess { playWav(context, it); status = "Playing Ollie’s summary." }
                            .onFailure { status = it.message ?: "Could not synthesize the summary." }
                    }
                },
            )
        }
    }
}

@Composable
private fun HomeScreen(
    modifier: Modifier,
    permissionsRevision: Int,
    language: String,
    baseUrl: String,
    onBaseUrl: (String) -> Unit,
    overlayRunning: Boolean,
    onWake: () -> Unit,
    onSleep: () -> Unit,
    onMic: () -> Unit,
    onOverlaySettings: () -> Unit,
    onAccessibilitySettings: () -> Unit,
    onTestConnection: () -> Unit,
    busy: Boolean,
    status: String,
    activityLog: List<String>,
) {
    val context = LocalContext.current
    var settingsOpen by remember { mutableStateOf(false) }
    val micReady = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val overlayReady = Settings.canDrawOverlays(context)
    val accessibilityReady = isAccessibilityEnabled(context)
    @Suppress("UNUSED_VARIABLE") val refresh = permissionsRevision

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = SoftBlue, modifier = Modifier.size(58.dp)) {
                androidx.compose.foundation.Image(painter = androidx.compose.ui.res.painterResource(R.drawable.ollie_plush), contentDescription = "Ollie mascot", modifier = Modifier.padding(6.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Ollie", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("Your little phone helper", color = Muted, fontSize = 14.sp)
            }
            IconButton(onClick = { settingsOpen = true }) { Icon(Icons.Default.Settings, "Settings", tint = Ink) }
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, CardBorder),
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Your phone, at your pace.", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text("Say one small goal. Ollie will help with the next step and pause when you need to decide.", color = Muted, fontSize = 14.sp)
                Button(
                    onClick = if (overlayRunning) onSleep else onWake,
                    modifier = Modifier.fillMaxWidth().height(58.dp),
                    shape = RoundedCornerShape(30.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White),
                ) {
                    Icon(if (overlayRunning) Icons.Default.Close else Icons.Default.Mic, null, tint = Color.White)
                    Spacer(Modifier.width(9.dp))
                    Text(if (overlayRunning) "Stop Ollie" else "Wake Ollie", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                if (status != "Ollie is ready when you are.") Text(status, color = Muted, fontSize = 13.sp)
            }
        }

        val allReady = micReady && overlayReady && accessibilityReady
        if (allReady) {
            Surface(color = Mint, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Check, null, tint = Color(0xFF25804A))
                    Spacer(Modifier.width(8.dp))
                    Text("All set — Ollie is ready", color = Color(0xFF25804A), fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Text("A few little switches", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            PermissionCard("Microphone", "Lets Ollie hear a short voice request.", micReady, "Allow", onMic)
            PermissionCard("Display over other apps", "Keeps Ollie close while you use your phone.", overlayReady, "Allow", onOverlaySettings)
            PermissionCard("Accessibility service", "Reads visible controls when you ask Ollie to help.", accessibilityReady, "Allow", onAccessibilitySettings)
        }

        Text("Recent activity", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, CardBorder)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activityLog.isEmpty()) Text("Your recent Ollie tasks will appear here.", color = Muted)
                activityLog.take(5).forEach { Text("•  ${humanReadableActivity(it)}", color = Ink, fontSize = 14.sp) }
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    if (settingsOpen) {
        AlertDialog(
            onDismissRequest = { settingsOpen = false },
            title = { Text("Ollie settings", color = Ink, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Voice language is detected automatically.", color = Muted, fontSize = 13.sp)
                    OutlinedTextField(value = baseUrl, onValueChange = onBaseUrl, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Backend URL") })
                    OutlinedButton(onClick = onTestConnection, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        if (busy) CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Settings, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp)); Text("Test Sarvam connection")
                    }
                    Text(status, color = Muted, fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton(onClick = { settingsOpen = false }) { Text("Done", color = DeepBlue) } },
            containerColor = Cream,
        )
    }
}

@Composable
private fun PermissionCard(title: String, detail: String, ready: Boolean, action: String, onClick: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CardBorder)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = if (ready) Mint else SoftBlue, shape = CircleShape, modifier = Modifier.size(40.dp)) {
                BoxCenter { if (ready) Icon(Icons.Default.Check, null, tint = Color(0xFF25804A)) else Icon(Icons.Default.Settings, null, tint = Color(0xFF3284A8)) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Ink, fontWeight = FontWeight.SemiBold)
                Text(detail, color = Muted, fontSize = 12.sp)
            }
            Spacer(Modifier.width(6.dp))
            if (!ready) Text(action, color = Color(0xFF17658A), fontSize = 11.sp, modifier = Modifier.clickable(onClick = onClick).padding(4.dp))
        }
    }
}

@Composable
private fun BoxCenter(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun BillsScreen(
    modifier: Modifier,
    language: String,
    result: JSONObject?,
    busy: Boolean,
    status: String,
    onCamera: () -> Unit,
    onUpload: () -> Unit,
    onListen: (String) -> Unit,
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Bills & forms", color = Ink, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text("A kind explanation for the paperwork you’ve been putting off.", color = Muted, fontSize = 15.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Lavender), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Ollie sends this document to Sarvam Document AI to read and explain it.", color = Ink)
                Button(onClick = onCamera, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) { Icon(Icons.Default.Mic, null); Spacer(Modifier.width(8.dp)); Text("Scan with camera") }
                OutlinedButton(onClick = onUpload, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) { Icon(Icons.Default.UploadFile, null); Spacer(Modifier.width(8.dp)); Text("Upload bill / PDF / image") }
            }
        }
        if (busy) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Ollie is reading…", color = Muted) }
        if (result != null) {
            val summary = result.optString("summary")
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Here’s the short version", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(summary, color = Ink)
                    result.optString("amount").takeIf { it.isNotBlank() && it != "null" }?.let { Text("Amount  ·  $it", color = Ink, fontWeight = FontWeight.SemiBold) }
                    result.optString("due_date").takeIf { it.isNotBlank() && it != "null" }?.let { Text("Due date  ·  $it", color = Ink, fontWeight = FontWeight.SemiBold) }
                    val points = result.optJSONArray("key_points") ?: JSONArray()
                    for (index in 0 until points.length()) Text("•  ${points.optString(index)}", color = Muted)
                    Text("A good next step", color = Ink, fontWeight = FontWeight.SemiBold)
                    Text(result.optString("suggested_next_step"), color = Muted)
                    Button(onClick = { onListen(result.optString("spoken_summary", summary)) }, shape = RoundedCornerShape(18.dp)) {
                        Icon(Icons.Default.Mic, null); Spacer(Modifier.width(8.dp)); Text("Listen in my language")
                    }
                }
            }
        } else Text(status, color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
    }
}

private fun uploadDocument(
    context: Context,
    baseUrl: String,
    language: String,
    uri: Uri,
    onBusy: (Boolean) -> Unit,
    onStatus: (String) -> Unit,
    onResult: (JSONObject) -> Unit,
) {
    onBusy(true)
    (context as ComponentActivity).lifecycleScope.launch {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                } ?: "ollie-document.pdf"
                val mime = context.contentResolver.getType(uri) ?: if (name.endsWith(".pdf", true)) "application/pdf" else "image/jpeg"
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not read selected file")
                Triple(name, mime, bytes)
            }
        }
        loaded.onSuccess { (name, mime, bytes) ->
            BackendClient.document(baseUrl.trimEnd('/'), name, mime, bytes, language) { response ->
                onBusy(false)
                response.onSuccess { onResult(it); onStatus("Bill or form explained in your language.") }
                    .onFailure { onStatus(it.message ?: "The document could not be read.") }
            }
        }.onFailure { onBusy(false); onStatus(it.message ?: "Could not open that file.") }
    }
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    val component = "${context.packageName}/${OllieAccessibilityService::class.java.name}"
    return enabled.split(':').any { it.equals(component, ignoreCase = true) }
}

private fun humanReadableActivity(value: String): String {
    val display = value
        .replace("com.google.android.youtube", "YouTube")
        .replace("com.whatsapp", "WhatsApp")
        .replace("com.instagram.android", "Instagram")
        .replace("com.android.chrome", "Chrome")
        .replace("com.android.settings", "Settings")
        .replace("Ask confirmation", "Needs your okay")
        .replace("ask_confirmation", "Needs your okay")
        .replace("Open app", "Opened")
        .replace("open_app", "Opened")
    return Regex("com\\.[A-Za-z0-9_.]+|org\\.[A-Za-z0-9_.]+").replace(display, "the app").trim().ifBlank { "Ollie helped with a task" }
}

private fun playWav(context: Context, bytes: ByteArray) {
    runCatching {
        val file = File(context.cacheDir, "ollie-reply.wav")
        file.writeBytes(bytes)
        val player = MediaPlayer()
        player.setDataSource(file.absolutePath)
        player.setOnCompletionListener { it.release(); file.delete() }
        player.setOnErrorListener { mediaPlayer, _, _ -> mediaPlayer.release(); file.delete(); true }
        player.prepareAsync()
        player.setOnPreparedListener { it.start() }
    }
}
