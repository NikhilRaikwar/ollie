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
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.graphicsLayer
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
private const val KEY_ACTIVITY = "activity_log"
private const val KEY_SCAN_LANGUAGE = "scan_language"
private const val KEY_SHOW_ME = "show_me"
private const val GITHUB_URL = "https://github.com/NikhilRaikwar/ollie"

private data class ActivityEntry(val title: String, val subtitle: String, val timestamp: Long)

private enum class LegalPage(val title: String) {
    PRIVACY("Privacy policy"), TERMS("Terms and conditions"), DATA("Data safety and permissions"),
    ACCESSIBILITY("Accessibility disclosure"),
}

class MainActivity : ComponentActivity() {
    private var refreshOnResume: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        BackendClient.health(BuildConfig.OLLIE_BACKEND_BASE_URL.trimEnd('/')) { /* silent Render warmup */ }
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
    val backendUrl = BuildConfig.OLLIE_BACKEND_BASE_URL.trimEnd('/')
    var tab by remember { mutableStateOf(0) }
    var settingsOpen by remember { mutableStateOf(false) }
    var legalPage by remember { mutableStateOf<LegalPage?>(null) }
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    var scanLanguage by remember { mutableStateOf(prefs.getString(KEY_SCAN_LANGUAGE, "auto") ?: "auto") }
    var scanFocus by remember { mutableStateOf("simple") }
    var permissionsRevision by remember { mutableStateOf(0) }
    var overlayRunning by remember { mutableStateOf(FloatingMascotOverlayService.isRunning) }
    var showMe by remember { mutableStateOf(prefs.getBoolean(KEY_SHOW_ME, false)) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Ollie is ready when you are.") }
    val activityLog = remember { mutableStateListOf<ActivityEntry>().apply { addAll(readActivity(prefs)) } }
    var documentResult by remember { mutableStateOf<JSONObject?>(null) }

    fun refresh() {
        showMe = prefs.getBoolean(KEY_SHOW_ME, false)
        permissionsRevision++
        overlayRunning = FloatingMascotOverlayService.isRunning
        activityLog.clear()
        activityLog.addAll(readActivity(prefs))
    }
    onRefresh(::refresh)

    fun processDocument(name: String, mime: String, bytes: ByteArray) {
        busy = true
        status = "Ollie is reading your document…"
        BackendClient.document(backendUrl, name, mime, bytes, scanLanguage, scanFocus) { result ->
            busy = false
            result.onSuccess { response ->
                documentResult = response
                status = "Document explained."
                addLocalActivity(prefs, "Scanned & explained document", "Ollie read the selected document", activityLog)
            }.onFailure { error -> status = friendlyBackendError(error) }
        }
    }

    val documentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadDocument(context, uri, { name, mime, bytes -> processDocument(name, mime, bytes) }, { status = it })
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) {
            val bytes = ByteArrayOutputStream().use { output -> bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output); output.toByteArray() }
            processDocument("ollie-camera-scan.jpg", "image/jpeg", bytes)
        }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionsRevision++
        status = if (granted) "Microphone ready. Wake Ollie when you want help." else "Ollie needs microphone access to hear a request."
    }

    Scaffold(
        containerColor = Cream,
        bottomBar = {
            if (!settingsOpen && legalPage == null) NavigationBar(containerColor = Color.White) {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("Home") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Default.Description, null) }, label = { Text("Scan & Explain") })
            }
        },
    ) { inset ->
        when {
            legalPage != null -> LegalScreen(legalPage!!, Modifier.padding(inset), onBack = { legalPage = null })
            settingsOpen -> SettingsScreen(
                modifier = Modifier.padding(inset),
                permissionsRevision = permissionsRevision,
                scanLanguage = scanLanguage,
                onScanLanguage = { value -> scanLanguage = value; prefs.edit().putString(KEY_SCAN_LANGUAGE, value).apply() },
                onBack = { settingsOpen = false },
                onAccessibilitySettings = { showAccessibilityDisclosure = true },
                onOverlaySettings = { activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) },
                onOpenLegal = { legalPage = it },
                onClearHistory = { prefs.edit().remove(KEY_ACTIVITY).apply(); activityLog.clear(); status = "Activity history cleared." },
                onOpenGithub = { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_URL))) },
            )
            tab == 0 -> HomeScreen(
                modifier = Modifier.padding(inset),
                permissionsRevision = permissionsRevision,
                overlayRunning = overlayRunning,
                status = status,
                activityLog = activityLog,
                showMe = showMe,
                onShowMe = { value -> showMe = value; prefs.edit().putBoolean(KEY_SHOW_ME, value).apply() },
                onOpenSettings = { settingsOpen = true },
                onWake = {
                    val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (!hasMic) micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    else if (!Settings.canDrawOverlays(context)) activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                    else {
                        val intent = Intent(context, FloatingMascotOverlayService::class.java)
                            .setAction(FloatingMascotOverlayService.ACTION_START)
                            .putExtra(FloatingMascotOverlayService.EXTRA_LANGUAGE, "unknown")
                        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
                        overlayRunning = true
                        status = "Ollie woke up — ready to help."
                        addLocalActivity(prefs, "Ollie woke up — ready to help", "Tap Ollie when you want to speak", activityLog)
                    }
                },
                onSleep = { context.stopService(Intent(context, FloatingMascotOverlayService::class.java)); overlayRunning = false; status = "Ollie is sleeping." },
                onMic = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                onOverlaySettings = { activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) },
                onAccessibilitySettings = { showAccessibilityDisclosure = true },
                onOpenLegal = { legalPage = it },
            )
            else -> ScanExplainScreen(
                modifier = Modifier.padding(inset),
                language = scanLanguage,
                focus = scanFocus,
                onFocus = { scanFocus = it },
                result = documentResult,
                busy = busy,
                status = status,
                onCamera = { cameraLauncher.launch(null) },
                onUpload = { documentLauncher.launch(arrayOf("application/pdf", "image/png", "image/jpeg")) },
                onListen = { text, languageCode ->
                    busy = true
                    BackendClient.synthesize(backendUrl, text, languageCode) { audio ->
                        busy = false
                        audio.onSuccess { playWav(context, it); status = "Playing Ollie’s explanation." }
                            .onFailure { status = friendlyBackendError(it) }
                    }
                },
            )
        }
    }

    if (showAccessibilityDisclosure) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosure = false },
            title = { Text("Why Ollie uses Accessibility", color = Ink, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Ollie uses Accessibility only to read visible screen controls and perform steps you ask for after you tap Ollie. " +
                        "Ollie does not monitor your phone in the background or harvest passwords or OTPs. Messages and forms require confirmation. Payments and deletion stay manual.",
                    color = Ink,
                )
            },
            confirmButton = {
                TextButton(onClick = { showAccessibilityDisclosure = false; activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                    Text("I understand & continue", color = DeepBlue)
                }
            },
            dismissButton = { TextButton(onClick = { showAccessibilityDisclosure = false }) { Text("Not now", color = Muted) } },
            containerColor = Cream,
        )
    }
}

@Composable
private fun HomeScreen(
    modifier: Modifier,
    permissionsRevision: Int,
    overlayRunning: Boolean,
    status: String,
    activityLog: List<ActivityEntry>,
    showMe: Boolean,
    onShowMe: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onWake: () -> Unit,
    onSleep: () -> Unit,
    onMic: () -> Unit,
    onOverlaySettings: () -> Unit,
    onAccessibilitySettings: () -> Unit,
    onOpenLegal: (LegalPage) -> Unit,
) {
    val context = LocalContext.current
    val micReady = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val overlayReady = Settings.canDrawOverlays(context)
    val accessibilityReady = isAccessibilityEnabled(context)
    @Suppress("UNUSED_VARIABLE") val refresh = permissionsRevision
    val motion = rememberInfiniteTransition(label = "Ollie motion")
    val float by motion.animateFloat(-2f, 2f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "Ollie float")
    val tilt by motion.animateFloat(-2f, 2f, infiniteRepeatable(tween(2400), RepeatMode.Reverse), label = "Ollie tilt")

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = SoftBlue, modifier = Modifier.size(58.dp)) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { AnimatedOllieView(it) },
                    modifier = Modifier.padding(6.dp).graphicsLayer { translationY = float.dp.toPx(); rotationZ = tilt },
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Ollie", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("Your little phone helper", color = Muted, fontSize = 14.sp)
            }
            IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Settings", tint = Ink) }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(24.dp), border = BorderStroke(1.dp, CardBorder)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Your phone, at your pace.", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text("Say one small goal. Ollie helps with the next step and pauses before sensitive actions.", color = Muted, fontSize = 14.sp)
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

        Text("Helping mode", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !showMe, onClick = { onShowMe(false) }, label = { Text("Do It For Me") })
            FilterChip(selected = showMe, onClick = { onShowMe(true) }, label = { Text("Show Me") })
        }
        Text(if (showMe) "Ollie highlights the control for you to tap." else "Ollie performs the requested steps.", color = Muted, fontSize = 13.sp)

        if (micReady && overlayReady && accessibilityReady) {
            Surface(color = Mint, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Check, null, tint = Color(0xFF25804A)); Spacer(Modifier.width(8.dp))
                    Text("All set — Ollie is ready", color = Color(0xFF25804A), fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Text("A few little switches", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            PermissionCard("Microphone", "Only used when you ask Ollie to listen.", micReady, "Allow", onMic)
            PermissionCard("Display over other apps", "Keeps the Ollie bubble close by.", overlayReady, "Allow", onOverlaySettings)
            PermissionCard("Accessibility service", "Reads visible controls when you ask Ollie to help.", accessibilityReady, "Review", onAccessibilitySettings)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Recent activity", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = onOpenSettings) { Text("Settings", color = DeepBlue) }
        }
        if (activityLog.isEmpty()) Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CardBorder)) {
            Text("Your recent Ollie tasks will appear here.", color = Muted, modifier = Modifier.padding(16.dp))
        } else activityLog.take(5).forEach { ActivityCard(it) }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            TextButton(onClick = { onOpenLegal(LegalPage.PRIVACY) }) { Text("Privacy", color = Muted) }
            Text("·", modifier = Modifier.padding(top = 12.dp), color = Muted)
            TextButton(onClick = { onOpenLegal(LegalPage.TERMS) }) { Text("Terms", color = Muted) }
            Text("·", modifier = Modifier.padding(top = 12.dp), color = Muted)
            TextButton(onClick = { onOpenLegal(LegalPage.DATA) }) { Text("Data safety", color = Muted) }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ActivityCard(entry: ActivityEntry) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CardBorder)) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = SoftBlue, shape = CircleShape, modifier = Modifier.size(38.dp)) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Check, null, tint = DeepBlue, modifier = Modifier.size(18.dp)) }
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(entry.subtitle, color = Muted, fontSize = 12.sp)
            }
            Text(relativeTime(entry.timestamp), color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SettingsScreen(
    modifier: Modifier,
    permissionsRevision: Int,
    scanLanguage: String,
    onScanLanguage: (String) -> Unit,
    onBack: () -> Unit,
    onAccessibilitySettings: () -> Unit,
    onOverlaySettings: () -> Unit,
    onOpenLegal: (LegalPage) -> Unit,
    onClearHistory: () -> Unit,
    onOpenGithub: () -> Unit,
) {
    val context = LocalContext.current
    val micReady = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val overlayReady = Settings.canDrawOverlays(context)
    val accessibilityReady = isAccessibilityEnabled(context)
    @Suppress("UNUSED_VARIABLE") val refresh = permissionsRevision
    val languages = listOf("Automatic" to "auto", "Hindi" to "hi-IN", "English" to "en-IN", "Tamil" to "ta-IN", "Telugu" to "te-IN", "Marathi" to "mr-IN", "Kannada" to "kn-IN", "Bengali" to "bn-IN", "Gujarati" to "gu-IN", "Malayalam" to "ml-IN", "Punjabi" to "pa-IN", "Odia" to "od-IN")

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Ink) }
            Text("Settings", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        }
        val followPrefs = context.getSharedPreferences("ollie_preferences", Context.MODE_PRIVATE)
        var handsFree by remember { mutableStateOf(followPrefs.getBoolean("follow", false)) }
        val callAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            handsFree = granted
            followPrefs.edit().putBoolean("follow", granted).apply()
        }
        SettingsCard("Hands-free replies", "Listen for 8 seconds after each reply. Phone state pauses listening during calls. Tap Stop anytime.") {
            androidx.compose.material3.Switch(checked = handsFree, onCheckedChange = { enabled ->
                if (enabled) callAccess.launch(Manifest.permission.READ_PHONE_STATE)
                else { handsFree = false; followPrefs.edit().putBoolean("follow", false).apply() }
            })
        }
        SettingsCard("Voice & language", "Voice requests are always detected automatically.") {
            Text("Scan & Explain preference", color = Ink, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                languages.forEach { (label, code) -> FilterChip(selected = scanLanguage == code, onClick = { onScanLanguage(code) }, label = { Text(label) }) }
            }
        }
        SettingsCard("Safety & permissions", "Ollie acts only after you ask it to help.") {
            PermissionRow("Microphone", micReady, "Allow", onClick = { context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) })
            PermissionRow("Display over apps", overlayReady, "Review", onOverlaySettings)
            PermissionRow("Accessibility", accessibilityReady, "Review", onAccessibilitySettings)
        }
        SettingsCard("Legal & policies", "Read what Ollie sends and how permissions work.") {
            PolicyButton("Privacy policy", onClick = { onOpenLegal(LegalPage.PRIVACY) })
            PolicyButton("Terms and conditions", onClick = { onOpenLegal(LegalPage.TERMS) })
            PolicyButton("Data safety & permissions", onClick = { onOpenLegal(LegalPage.DATA) })
            PolicyButton("Accessibility disclosure", onClick = { onOpenLegal(LegalPage.ACCESSIBILITY) })
        }
        SettingsCard("Activity history", "Recent activity is stored on this device.") {
            OutlinedButton(onClick = onClearHistory, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) { Text("Clear activity history") }
        }
        SettingsCard("About Ollie", "Version ${BuildConfig.VERSION_NAME} · Open source under the MIT license") {
            PolicyButton("Ollie on GitHub", onClick = onOpenGithub)
            PolicyButton("MIT license", onClick = { onOpenLegal(LegalPage.TERMS) })
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SettingsCard(title: String, subtitle: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, CardBorder)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 13.sp)
            content()
        }
    }
}

@Composable
private fun PermissionRow(title: String, ready: Boolean, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ready) Icons.Default.Check else Icons.Default.Security, null, tint = if (ready) Color(0xFF25804A) else DeepBlue, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(9.dp))
        Text(title, color = Ink, modifier = Modifier.weight(1f))
        TextButton(onClick = onClick, enabled = !ready) { Text(if (ready) "Ready" else action, color = if (ready) Color(0xFF25804A) else DeepBlue) }
    }
}

@Composable
private fun PolicyButton(title: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(title, modifier = Modifier.fillMaxWidth(), color = DeepBlue) }
}

@Composable
private fun LegalScreen(page: LegalPage, modifier: Modifier, onBack: () -> Unit) {
    val text = when (page) {
        LegalPage.PRIVACY -> privacyPolicy
        LegalPage.TERMS -> termsPolicy
        LegalPage.DATA -> dataPolicy
        LegalPage.ACCESSIBILITY -> accessibilityDisclosure
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Ink) }
            Text(page.title, color = Ink, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, CardBorder)) {
            if (page == LegalPage.DATA) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Permission", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    listOf(
                        "READ_PHONE_STATE" to "Optional call detection for hands-free mode.",
                        "RECORD_AUDIO" to "Captures requests and optional 8-second follow-ups.",
                        "SYSTEM_ALERT_WINDOW" to "Shows the floating Ollie bubble over other apps.",
                        "AccessibilityService" to "Reads visible controls and performs a requested step; no background screen-monitoring loop.",
                        "INTERNET" to "Connects to Ollie’s backend and Sarvam AI over HTTPS.",
                        "Camera / media picker" to "Opens the system camera and picker for scans; no broad storage access.",
                    ).forEach { (permission, reason) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                            Text(permission, color = Ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(128.dp))
                            Text(reason, color = Muted, modifier = Modifier.weight(1f), lineHeight = 19.sp)
                        }
                    }
                }
            } else Text(text, color = Ink, modifier = Modifier.padding(18.dp), lineHeight = 21.sp)
        }
        Spacer(Modifier.height(12.dp))
    }
}

private const val privacyPolicy = """Ollie is a voice-first phone helper. It uses your microphone after you tap Ollie and during optional eight-second follow-ups and start a request. The short recording is sent over HTTPS to the Ollie backend, then processed by Sarvam Saaras for transcription, Sarvam 105B for planning, and Bulbul for spoken replies. The app removes its temporary audio file after the request.

When you ask Ollie to help with another app, Ollie may send a compact snapshot of visible screen controls to its backend so it can identify the next step. Password and OTP fields are redacted when Android exposes those labels. Ollie does not run a background screen-monitoring loop.

When you scan a file or image, it is sent over HTTPS to the Ollie backend and Sarvam Document AI for reading, then Sarvam 105B prepares the explanation. Sarvam Document AI keeps uploaded documents and results for 45 days by default. Ollie does not keep a permanent copy of your upload.

Ollie has no advertisements and does not sell personal data. Recent activity titles are stored on this device and can be cleared in Settings. Network services may retain request data according to their published policies."""

private const val termsPolicy = """Ollie is open-source software released under the MIT License. The software is provided without warranty; see the LICENSE file in the project repository.

Ollie can read visible controls and perform steps after you ask it to help. Review the screen and the confirmation prompt before sending messages or posts, or submitting forms. Payments, codes and deletion stay manual. You remain responsible for actions you approve.

Ollie is a general phone helper and does not provide legal, medical, or financial advice. Check important dates, amounts, instructions, and decisions with the original source or a qualified person. Use the app lawfully and only on devices and accounts you are allowed to access."""

private const val accessibilityDisclosure = """Ollie uses Android Accessibility to read the visible controls on your screen and carry out the steps you request. In Show Me mode it highlights the control so you can tap it yourself.

When you request help, a compact snapshot of visible controls may be sent to the Ollie backend and processed by Sarvam to identify the next step. Ollie does not run a background screen-monitoring loop.

You can turn off Ollie screen helper at any time in Android Settings > Accessibility. Optional hands-free mode listens for eight seconds after replies. Tap Stop to end it."""

private const val dataPolicy = """Permission                         Why Ollie asks
RECORD_AUDIO                       Captures a short voice request after you tap Ollie and during optional eight-second follow-ups.
SYSTEM_ALERT_WINDOW                Shows the floating Ollie bubble over other apps.
AccessibilityService               Reads visible controls and performs a step you asked for; Ollie does not monitor in the background.
INTERNET                           Sends requests to the Ollie backend and Sarvam AI over HTTPS.
Camera / media picker              The camera opens through Android’s system camera flow; photos and PDFs are selected through Android’s system document picker. Ollie does not request broad storage access.

Before enabling Accessibility, Ollie explains its use and asks you to continue. Calls and sending require confirmation. Payments and deletion stay manual. Document AI uploads and results are retained by Sarvam for 45 days by default; clear local activity at any time from Settings."""

@Composable
private fun ScanExplainScreen(
    modifier: Modifier,
    language: String,
    focus: String,
    onFocus: (String) -> Unit,
    result: JSONObject?,
    busy: Boolean,
    status: String,
    onCamera: () -> Unit,
    onUpload: () -> Unit,
    onListen: (String, String) -> Unit,
) {
    val quickActions = listOf("Explain simply" to "simple", "Dates & amounts" to "dates_amounts", "What next?" to "next_step", "Read aloud" to "read_aloud")
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Scan & Explain", color = Ink, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text("Understand a bill, notice, prescription, letter, screenshot, or product label.", color = Muted, fontSize = 15.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, CardBorder)) {
            Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onCamera, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp)) {
                        Icon(Icons.Default.Mic, null); Spacer(Modifier.width(7.dp)); Text("Camera")
                    }
                    OutlinedButton(onClick = onUpload, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp)) {
                        Icon(Icons.Default.UploadFile, null); Spacer(Modifier.width(7.dp)); Text("Gallery / PDF")
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    quickActions.forEach { (label, id) -> FilterChip(selected = focus == id, onClick = { onFocus(id) }, label = { Text(label) }) }
                }
                Text("Scan language: ${languageLabel(language)}", color = Muted, fontSize = 12.sp)
            }
        }
        if (busy) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Ollie is reading…", color = Muted) }
        else if (result == null) Text(status, color = Muted, fontSize = 13.sp)
        if (result != null) {
            val summary = result.optString("summary")
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, CardBorder)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Here’s the short version", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(summary, color = Ink)
                    result.optString("amount").takeIf { it.isNotBlank() && it != "null" }?.let { Text("Amount · $it", color = Ink, fontWeight = FontWeight.SemiBold) }
                    result.optString("due_date").takeIf { it.isNotBlank() && it != "null" }?.let { Text("Date · $it", color = Ink, fontWeight = FontWeight.SemiBold) }
                    val points = result.optJSONArray("key_points") ?: JSONArray()
                    for (index in 0 until points.length()) Text("• ${points.optString(index)}", color = Muted)
                    Text("A good next step", color = Ink, fontWeight = FontWeight.SemiBold)
                    Text(result.optString("suggested_next_step"), color = Muted)
                    Button(onClick = { onListen(result.optString("spoken_summary", summary), result.optString("language_code", "hi-IN")) }, shape = RoundedCornerShape(18.dp)) {
                        Icon(Icons.Default.Mic, null); Spacer(Modifier.width(8.dp)); Text("Read aloud")
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun PermissionCard(title: String, detail: String, ready: Boolean, action: String, onClick: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CardBorder)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = if (ready) Mint else SoftBlue, shape = CircleShape, modifier = Modifier.size(40.dp)) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) { if (ready) Icon(Icons.Default.Check, null, tint = Color(0xFF25804A)) else Icon(Icons.Default.Settings, null, tint = DeepBlue) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(title, color = Ink, fontWeight = FontWeight.SemiBold); Text(detail, color = Muted, fontSize = 12.sp) }
            if (!ready) TextButton(onClick = onClick) { Text(action, color = DeepBlue) }
        }
    }
}

private fun loadDocument(
    context: Context,
    uri: Uri,
    onLoaded: (String, String, ByteArray) -> Unit,
    onError: (String) -> Unit,
) {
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
        loaded.onSuccess { (name, mime, bytes) -> onLoaded(name, mime, bytes) }
            .onFailure { onError(it.message ?: "Could not open that file.") }
    }
}

private fun readActivity(prefs: android.content.SharedPreferences): List<ActivityEntry> {
    val stored = prefs.getString(KEY_ACTIVITY, "").orEmpty()
    if (stored.isBlank()) return emptyList()
    return runCatching {
        val json = JSONArray(stored)
        (0 until json.length()).mapNotNull { index ->
            val item = json.optJSONObject(index) ?: return@mapNotNull null
            ActivityEntry(item.optString("title"), item.optString("subtitle"), item.optLong("timestamp"))
        }.filter { it.title.isNotBlank() }.take(5)
    }.getOrElse {
        stored.lines().filter(String::isNotBlank).take(5).map { ActivityEntry(cleanActivity(it), "Ollie helped with a task", System.currentTimeMillis()) }
    }
}

private fun addLocalActivity(prefs: android.content.SharedPreferences, title: String, subtitle: String, list: MutableList<ActivityEntry>) {
    val entry = ActivityEntry(cleanActivity(title), subtitle, System.currentTimeMillis())
    list.add(0, entry)
    while (list.size > 5) list.removeAt(list.lastIndex)
    saveActivity(prefs, list)
}

private fun saveActivity(prefs: android.content.SharedPreferences, list: List<ActivityEntry>) {
    val json = JSONArray()
    list.take(5).forEach { item ->
        json.put(JSONObject().put("title", cleanActivity(item.title)).put("subtitle", item.subtitle).put("timestamp", item.timestamp))
    }
    prefs.edit().putString(KEY_ACTIVITY, json.toString()).apply()
}

private fun cleanActivity(value: String): String {
    val cleaned = value
        .replace("ask_confirmation", "Needs your okay")
        .replace("com.google.android.youtube", "YouTube")
        .replace("com.whatsapp", "WhatsApp")
        .replace("com.instagram.android", "Instagram")
        .replace("com.android.chrome", "Chrome")
        .replace("com.android.settings", "Settings")
    return Regex("com\\.[A-Za-z0-9_.]+|org\\.[A-Za-z0-9_.]+").replace(cleaned, "the app").trim().take(80).ifBlank { "Ollie helped with a task" }
}

private fun relativeTime(timestamp: Long): String {
    val seconds = ((System.currentTimeMillis() - timestamp).coerceAtLeast(0) / 1000)
    return when {
        seconds < 60 -> "just now"
        seconds < 3600 -> "${seconds / 60}m ago"
        seconds < 86_400 -> "${seconds / 3600}h ago"
        else -> "${seconds / 86_400}d ago"
    }
}

private fun languageLabel(code: String): String = when (code) {
    "auto" -> "detected automatically"
    "hi-IN" -> "Hindi"
    "en-IN" -> "English"
    "ta-IN" -> "Tamil"
    "te-IN" -> "Telugu"
    "mr-IN" -> "Marathi"
    "kn-IN" -> "Kannada"
    "bn-IN" -> "Bengali"
    "gu-IN" -> "Gujarati"
    else -> "detected automatically"
}

private fun friendlyBackendError(error: Throwable): String = when {
    error.message?.contains("502") == true || error.message?.contains("503") == true -> "Ollie is waking up. Please try once more in a moment."
    else -> "Ollie couldn’t finish that request. Please try again."
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    val component = "${context.packageName}/${OllieAccessibilityService::class.java.name}"
    return enabled.split(':').any { it.equals(component, ignoreCase = true) }
}

private fun playWav(context: Context, bytes: ByteArray) {
    runCatching {
        val file = File(context.cacheDir, "ollie-reply.wav")
        file.writeBytes(bytes)
        val player = MediaPlayer()
        player.setDataSource(file.absolutePath)
        player.setOnCompletionListener { it.release(); file.delete() }
        player.setOnErrorListener { mediaPlayer, _, _ -> mediaPlayer.release(); file.delete(); true }
        player.setOnPreparedListener { it.start() }
        player.prepareAsync()
    }
}
