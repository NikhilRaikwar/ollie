package ai.ollie.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.History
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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

private val Cream = Color(0xFFFDFBF7)
private val Sky = Color(0xFF38BDF8)
internal val DeepBlue = Color(0xFF2563EB)
internal val Ink = Color(0xFF263744)
internal val Muted = Color(0xFF6F7E85)
private val Mint = Color(0xFFE8F7EE)
private val SoftBlue = Color(0xFFEAF7FD)
private val Lavender = Color(0xFFF1EDFB)
internal val CardBorder = Color(0xFFE7E2D8)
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
    val screenshotRequested = activity.intent.getBooleanExtra("explain_screenshot", false)
    var tab by rememberSaveable { mutableIntStateOf(if (screenshotRequested) 1 else 0) }
    var offerScreenshot by rememberSaveable { mutableStateOf(screenshotRequested) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var legalPage by rememberSaveable { mutableStateOf<LegalPage?>(null) }
    BackHandler(enabled = legalPage != null || settingsOpen || tab != 0) {
        when {
            legalPage != null -> legalPage = null
            settingsOpen -> settingsOpen = false
            else -> tab = 0
        }
    }
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    var scanLanguage by remember { mutableStateOf(prefs.getString("reply_language", prefs.getString(KEY_SCAN_LANGUAGE, "auto")) ?: "auto") }
    var scanFocus by remember { mutableStateOf("simple") }
    var permissionsRevision by remember { mutableIntStateOf(0) }
    var bankingPause by rememberSaveable { mutableStateOf(BankingPause.IDLE) }
    var languagePicker by remember { mutableStateOf(false) }
    var feedbackOpen by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<String?>(null) }
    var updateStatus by remember { mutableStateOf("Check for updates") }
    var checking by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun checkRelease(force: Boolean) {
        if (checking) return
        checking = true
        scope.launch {
            try {
                update = AppUpdates.latest(prefs, force)
                updateStatus = if (update == null) "Up to date · Check again" else "Download $update"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                updateStatus = "Check again"
            } finally { checking = false }
        }
    }
    fun downloadRelease() {
        val tag = update ?: return
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdates.download(tag)))) }
            .onFailure { android.widget.Toast.makeText(context, "Open GitHub Releases in your browser.", android.widget.Toast.LENGTH_LONG).show() }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { checkRelease(false) }
    val changeLanguage: (String) -> Unit = {
        scanLanguage = it
        prefs.edit().putString(KEY_SCAN_LANGUAGE, it).putString("reply_language", it).apply()
    }
    if (languagePicker) LanguagePicker(scanLanguage, changeLanguage) { languagePicker = false }
    if (feedbackOpen) FeedbackDialog { feedbackOpen = false }
    var overlayRunning by remember { mutableStateOf(FloatingMascotOverlayService.isRunning) }
    var showMe by remember { mutableStateOf(prefs.getBoolean(KEY_SHOW_ME, false)) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Ollie is ready when you are.") }
    var scanStatus by remember { mutableStateOf("") }
    val activityLog = remember { mutableStateListOf<ActivityEntry>().apply { addAll(readActivity(prefs)) } }
    var documentResult by remember { mutableStateOf<JSONObject?>(null) }

    fun checkPause(timedOut: Boolean) = BankingPause.check(
        ollieAccessibilitySetting(context), OllieAccessibilityService.current() != null,
        FloatingMascotOverlayService.isRunning, timedOut
    )

    androidx.compose.runtime.LaunchedEffect(bankingPause) {
        if (bankingPause != BankingPause.STOPPING) return@LaunchedEffect
        // stopService and disableSelf both complete asynchronously.
        for (attempt in 1..20) {
            kotlinx.coroutines.delay(100)
            if (checkPause(false) == BankingPause.OFF) break
        }
        bankingPause = checkPause(true)
        overlayRunning = FloatingMascotOverlayService.isRunning
        permissionsRevision++
    }

    fun refresh() {
        showMe = prefs.getBoolean(KEY_SHOW_ME, false)
        permissionsRevision++
        overlayRunning = FloatingMascotOverlayService.isRunning
        when (bankingPause) {
            BankingPause.CHECK_SETTINGS -> bankingPause = checkPause(true)
            BankingPause.OFF -> if (checkPause(true) != BankingPause.OFF) bankingPause = BankingPause.IDLE
            else -> Unit
        }
        activityLog.clear()
        activityLog.addAll(readActivity(prefs))
    }
    onRefresh(::refresh)
    androidx.compose.runtime.LaunchedEffect(permissionsRevision) {
        if (prefs.getBoolean("banking_stopped", false) && bankingPause == BankingPause.IDLE) {
            bankingPause = BankingPause.STOPPING
            status = "Ollie is ready when you are."
        }
    }

    var reading by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { ScanSpeaker.stop() }
    }
    fun readSummary(response: JSONObject) {
        if (reading) { ScanSpeaker.stop(); return }
        val spoken = response.optString("spoken_summary").takeUnless { it.isBlank() || it == "null" }
            ?: response.optString("summary")
        val language = response.optString("language_code", "hi-IN")
        reading = true
        scanStatus = "Reading aloud…"
        ScanSpeaker.read(backendUrl, spoken, language) { ok ->
            reading = false
            scanStatus = if (ok) "Document explained." else "Audio unavailable. Tap Read aloud to retry."
        }
    }
    fun processDocument(name: String, mime: String, bytes: ByteArray) {
        ScanSpeaker.stop()
        documentResult = null
        busy = true
        scanStatus = "Ollie is reading your document…"
        BackendClient.document(backendUrl, name, mime, bytes, scanLanguage, scanFocus) { result ->
            busy = false
            result.onSuccess { response ->
                documentResult = response
                scanStatus = "Document explained."
                if (scanFocus == "read_aloud" && activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) readSummary(response)
                addLocalActivity(prefs, "Scanned & explained document", "Ollie read the selected document", activityLog)
            }.onFailure { error -> scanStatus = friendlyBackendError(error) }
        }
    }

    val documentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadDocument(context, uri, { name, mime, bytes -> processDocument(name, mime, bytes) }, { scanStatus = it })
    }
    val screenshotPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !Shield.active) loadDocument(context, uri, { name, mime, bytes ->
            if (!Shield.active && mime in setOf("image/png", "image/jpeg")) {
                scanFocus = "next_step"
                processDocument(name, mime, bytes)
            }
        }, { scanStatus = it })
    }
    if (offerScreenshot) AlertDialog(
        onDismissRequest = { offerScreenshot = false },
        title = { Text("Explain one screenshot?") },
        text = { Text("Choose a cropped screenshot of a public screen. Ollie sends only the image you pick to Sarvam Document AI for a suggested next step. No automatic taps. Leave out chats, banking, passwords and verification codes.") },
        dismissButton = { TextButton(onClick = { offerScreenshot = false }) { Text("Cancel") } },
        confirmButton = { TextButton(onClick = {
            offerScreenshot = false
            if (!Shield.active) screenshotPicker.launch(arrayOf("image/png", "image/jpeg"))
            else scanStatus = "Screen help is paused for banking."
        }) { Text("Choose screenshot") } }
    )
    val scanFile = java.io.File(context.cacheDir, "scans/camera.jpg")
    fun scanUri() = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".scans", scanFile)
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        if (saved) loadDocument(context, scanUri(), { _, _, bytes ->
            scanFile.delete()
            processDocument("scan.jpg", "image/jpeg", bytes)
        }, { scanFile.delete(); scanStatus = it }) else scanFile.delete()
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
                onPickLanguage = { languagePicker = true },
                running = overlayRunning, activityLog = activityLog,
                onVoiceChange = { permissionsRevision++ },
                onFeedback = { feedbackOpen = true },
                updateLabel = if (checking) "Checking…" else updateStatus,
                onUpdate = { if (update == null) checkRelease(true) else downloadRelease() },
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
                language = scanLanguage,
                onPickLanguage = { languagePicker = true },
                onVoiceChange = { permissionsRevision++ },
                bankingPause = bankingPause,
                onPauseForBanking = {
                    bankingPause = BankingPause.STOPPING
                    ScanSpeaker.stop()
                    PendingActionController.clear()
                    context.stopService(Intent(context, FloatingMascotOverlayService::class.java))
                    status = "Ollie is ready when you are."
                    runCatching { OllieAccessibilityService.current()?.pauseForBanking() }
                },
                onWake = wake@{
                    if (Shield.active || bankingPause == BankingPause.CHECK_SETTINGS) {
                        showAccessibilityDisclosure = true
                        return@wake
                    }
                    bankingPause = BankingPause.IDLE
                    val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (!hasMic) micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    else if (!Settings.canDrawOverlays(context)) activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                    else {
                        val intent = Intent(context, FloatingMascotOverlayService::class.java)
                            .setAction(FloatingMascotOverlayService.ACTION_START)
                            .putExtra(FloatingMascotOverlayService.EXTRA_LANGUAGE, "unknown")
                        context.startForegroundService(intent)
                        overlayRunning = true
                        status = "Ollie is ready when you are."
                        addLocalActivity(prefs, "Ollie woke up — ready to help", "Tap Ollie when you want to speak", activityLog)
                    }
                },
                onSleep = { context.stopService(Intent(context, FloatingMascotOverlayService::class.java)); overlayRunning = false; status = "Ollie is ready when you are." },
                onMic = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                onOverlaySettings = { activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) },
                onAccessibilitySettings = { showAccessibilityDisclosure = true },
            )
            else -> ScanExplainScreen(
                modifier = Modifier.padding(inset),
                language = scanLanguage,
                onPickLanguage = { languagePicker = true },
                focus = scanFocus,
                onFocus = { selected ->
                    scanFocus = selected
                    if (selected == "read_aloud") documentResult?.let(::readSummary)
                    else ScanSpeaker.stop()
                },
                reading = reading,
                result = documentResult,
                busy = busy,
                status = scanStatus,
                onCamera = { runCatching {
                    scanFile.parentFile?.mkdirs()
                    cameraLauncher.launch(scanUri())
                }.onFailure { scanStatus = "Camera unavailable. Choose a photo instead." } },
                onScreenshot = { offerScreenshot = true },
                onUpload = { documentLauncher.launch(arrayOf("application/pdf", "image/png", "image/jpeg")) },
                onListen = { documentResult?.let(::readSummary) },
            )
        }
    }

    if (showAccessibilityDisclosure) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosure = false },
            title = { Text("Ollie screen helper", color = Ink, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "In Android Accessibility, choose Ollie screen helper to turn it on or off. If you paused for banking, finish banking first.\n\n" +
                        "When you ask for help, Ollie reads visible controls and can tap or type for you. Screen text may go to Ollie’s backend and Sarvam AI to plan a step. " +
                        "Ollie checks which app is open to pause for banking. It skips protected fields. You send messages and handle payments yourself.",
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    color = Ink,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showAccessibilityDisclosure = false
                    runCatching { activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        .onFailure { android.widget.Toast.makeText(context, "In Android Settings, search for Accessibility, then select Ollie screen helper.", android.widget.Toast.LENGTH_LONG).show() }
                }) {
                    Text("I understand & continue", color = DeepBlue)
                }
            },
            dismissButton = { TextButton(onClick = { showAccessibilityDisclosure = false }) { Text("Not now", color = Muted) } },
            containerColor = Cream,
        )
    }
}

@Composable
private fun BankingPauseCard(state: BankingPause, onPause: () -> Unit, onAccessibilitySettings: () -> Unit) {
    if (state == BankingPause.IDLE) {
        TextButton(onClick = onPause, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Security, null, tint = DeepBlue, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Pause for UPI / Banking", color = DeepBlue)
        }
        return
    }
    val off = state == BankingPause.OFF
    val manual = state == BankingPause.CHECK_SETTINGS
    Surface(color = if (off) Mint else SoftBlue, shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (off) Icons.Default.Check else Icons.Default.Security, null, tint = Ink)
                Spacer(Modifier.width(8.dp))
                Text(when (state) {
                    BankingPause.IDLE -> "UPI & banking"
                    BankingPause.STOPPING -> "Turning off Ollie…"
                    BankingPause.OFF -> "Ollie Accessibility is off"
                    BankingPause.CHECK_SETTINGS -> "Check Android Settings"
                }, color = Ink, fontWeight = FontWeight.SemiBold)
            }
            Text(when (state) {
                BankingPause.IDLE -> ""
                BankingPause.STOPPING -> "Waiting for Android to confirm screen access is off."
                BankingPause.OFF -> "Reopen your payment app. Restore access in Settings only after banking."
                BankingPause.CHECK_SETTINGS -> "Android hasn’t confirmed the pause. In Accessibility, turn off Ollie screen helper. Then close and reopen your payment app."
            }, color = Ink, fontSize = 14.sp)
            if (manual) {
                OutlinedButton(
                    onClick = onAccessibilitySettings,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Open Accessibility settings", color = Ink)
                }
            }
        }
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
    language: String,
    onPickLanguage: () -> Unit,
    onVoiceChange: () -> Unit,
    bankingPause: BankingPause,
    onPauseForBanking: () -> Unit,
    onWake: () -> Unit,
    onSleep: () -> Unit,
    onMic: () -> Unit,
    onOverlaySettings: () -> Unit,
    onAccessibilitySettings: () -> Unit,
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
        val voicePrefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val strictWake = voicePrefs.getBoolean("strict_wake", true)
        val phrase = if (strictWake) "Hey Ollie" else "Ollie"
        val voiceOn = voicePrefs.getBoolean("wake", false) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        val paused = bankingPause != BankingPause.IDLE
        val hindi = language == "hi-IN"
        Surface(color = SoftBlue, shape = RoundedCornerShape(26.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(when {
                    paused -> "Banking pause"
                    overlayRunning && voiceOn -> if (hindi) "“$phrase” बोलें" else "Say “$phrase”"
                    overlayRunning -> if (hindi) "ऑली तैयार है" else "Ollie is awake"
                    else -> if (hindi) "आज क्या करना है?" else "What can I help with?"
                }, color = Ink, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                if (!paused) Text(when {
                    voiceOn -> if (hindi) "जैसे “$phrase, यूट्यूब खोलो”" else "Try “$phrase, open YouTube”"
                    overlayRunning -> if (hindi) "बोलने के लिए बबल दबाएँ।" else "Tap the floating bubble and speak."
                    else -> if (hindi) "ऑली को जगाएँ, फिर बबल दबाकर बोलें।" else "Wake Ollie, then tap the bubble to talk."
                }, color = Ink, fontSize = 15.sp)
                if (paused) BankingPauseCard(bankingPause, onPauseForBanking, onAccessibilitySettings)
                if (!paused || bankingPause == BankingPause.OFF) Button(
                    onClick = when { paused -> onAccessibilitySettings; overlayRunning -> onSleep; else -> onWake },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White)
                ) {
                    Icon(when { paused -> Icons.Default.Security; overlayRunning -> Icons.Default.Close; else -> Icons.Default.Mic }, null)
                    Spacer(Modifier.width(8.dp))
                    Text(when {
                        paused -> "Open Accessibility settings"
                        overlayRunning -> if (hindi) "ऑली रोकें" else "Stop Ollie"
                        else -> if (hindi) "ऑली जगाएँ" else "Wake Ollie"
                    }, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                if (!paused && status != "Ollie is ready when you are.") Text(status, color = Muted, fontSize = 13.sp)
            }
        }
        if (!paused) {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, CardBorder)) {
                AccessibilityShortcut(accessibilityReady, onAccessibilitySettings, inset = true)
                if (!micReady) PolicyButton("Allow microphone", onClick = onMic)
                else if (!overlayReady) PolicyButton("Allow the floating bubble", onClick = onOverlaySettings)
                ConversationControls(language, onPickLanguage, permissionsRevision, onVoiceChange)
            }
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFFEDEAE4), CircleShape).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(false, true).forEach { guided ->
                Surface(onClick = { onShowMe(guided) }, modifier = Modifier.weight(1f), shape = CircleShape,
                    color = if (guided == showMe) Color.White else Color.Transparent) {
                    Text(if (guided) (if (hindi) "सिखाएँ" else "Guide me") else (if (hindi) "कर दें" else "Do it for me"),
                        Modifier.padding(vertical = 13.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontWeight = FontWeight.SemiBold, color = if (guided == showMe) DeepBlue else Muted)
                }
            }
        }
        if (!paused) BankingPauseCard(bankingPause, onPauseForBanking, onAccessibilitySettings)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Recent activity", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))

        }
        if (activityLog.isEmpty()) Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CardBorder)) {
            Text("Your recent Ollie tasks will appear here.", color = Muted, modifier = Modifier.padding(16.dp))
        } else activityLog.take(3).forEach { ActivityCard(it) }

        TextButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) { Text("History, privacy & settings", color = DeepBlue) }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ActivityCard(entry: ActivityEntry) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CardBorder)) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = SoftBlue, shape = CircleShape, modifier = Modifier.size(38.dp)) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.History, null, tint = DeepBlue, modifier = Modifier.size(18.dp)) }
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
    onPickLanguage: () -> Unit,
    running: Boolean,
    activityLog: List<ActivityEntry>,
    onVoiceChange: () -> Unit,
    onFeedback: () -> Unit,
    updateLabel: String,
    onUpdate: () -> Unit,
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


    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Ink) }
            Text("Settings", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        }
        val followPrefs = context.getSharedPreferences("ollie_preferences", Context.MODE_PRIVATE)
        AccessibilityShortcut(accessibilityReady, onAccessibilitySettings)
        SettingsCard("Help & updates", "Ollie " + BuildConfig.VERSION_NAME + " · Checks GitHub on launch") {
            PolicyButton(updateLabel, onClick = onUpdate)
            PolicyButton("Send feedback", onClick = onFeedback)
        }
        val wakeEnabled = followPrefs.getBoolean("wake", false)
        var strict by remember { mutableStateOf(followPrefs.getBoolean("strict_wake", true)) }
        SettingsCard("Voice activation", "Voice wake runs only while Ollie is awake. Phone access lets it pause during calls.") {
            VoiceControls(running, permissionsRevision, onVoiceChange)
            PolicyButton("Reply language · " + VoiceOptions.languages[scanLanguage], onClick = onPickLanguage)
            if (wakeEnabled) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Require “Hey Ollie”", Modifier.weight(1f), color = Ink)
                    androidx.compose.material3.Switch(checked = strict, onCheckedChange = {
                        strict = it
                        followPrefs.edit().putBoolean("strict_wake", it).apply()
                    })
                }
                Text(if (strict) "Best for noisy rooms. Say “Hey Ollie” to start."
                    else "Say “Ollie” before each request. Short names can trigger by mistake.",
                    color = Muted, fontSize = 13.sp)
            }
        }
        var contacts by remember { mutableStateOf(followPrefs.getBoolean("contacts", false) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) }
        var directCalls by remember { mutableStateOf(followPrefs.getBoolean("direct_calls", false) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) }
        val contactPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            contacts = granted
            followPrefs.edit().putBoolean("contacts", granted).apply()
        }
        val callingPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            directCalls = grants[Manifest.permission.CALL_PHONE] == true && grants[Manifest.permission.READ_PHONE_STATE] == true
            followPrefs.edit().putBoolean("direct_calls", directCalls).apply()
        }
        SettingsCard("Find saved contacts", "Look up names on this phone for calls and WhatsApp drafts. Choose the number before continuing. Your address book stays on this device.") {
            androidx.compose.material3.Switch(checked = contacts, onCheckedChange = { enabled ->
                if (enabled) contactPermission.launch(Manifest.permission.READ_CONTACTS)
                else {
                    contacts = false
                    directCalls = false
                    followPrefs.edit().putBoolean("contacts", false).putBoolean("direct_calls", false).apply()
                }
            })
        }
        if (contacts) SettingsCard("Call after confirmation", "Tap Call on a number you reviewed to place a regular phone call. Phone state pauses voice during calls. Leave off to use the dialer.") {
            androidx.compose.material3.Switch(checked = directCalls, onCheckedChange = { enabled ->
                if (enabled) callingPermissions.launch(arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE))
                else { directCalls = false; followPrefs.edit().putBoolean("direct_calls", false).apply() }
            })
        }
        SettingsCard("Safety & permissions", "For banking, Ollie stops and turns off its Accessibility service. You can also pause it before opening a payment app. Re-enable it manually when finished.") {
            PermissionRow("Microphone", micReady, "Allow", onClick = { context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) })
            PermissionRow("Display over apps", overlayReady, "Review", onOverlaySettings)
        }
        SettingsCard("Legal & policies", "Read what Ollie sends and how permissions work.") {
            PolicyButton("Privacy policy", onClick = { onOpenLegal(LegalPage.PRIVACY) })
            PolicyButton("Terms and conditions", onClick = { onOpenLegal(LegalPage.TERMS) })
            PolicyButton("Data safety & permissions", onClick = { onOpenLegal(LegalPage.DATA) })
            PolicyButton("Accessibility disclosure", onClick = { onOpenLegal(LegalPage.ACCESSIBILITY) })
        }
        SettingsCard("Activity history", "Recent activity is stored on this device.") {
            activityLog.forEach { ActivityCard(it) }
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
                        "READ_CONTACTS" to "Optional on-device phone and WhatsApp contact lookup.",
                        "CALL_PHONE" to "Optional calls after you tap a specific number to confirm.",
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

private const val privacyPolicy = """Ollie checks GitHub for new releases on startup at most twice a day, or when you request a check. Feedback you choose to send is delivered to the developer through Resend. Do not include sensitive information.

Ollie is a voice-first phone helper. It uses your microphone after you tap Ollie and during optional eight-second follow-ups. Optional wake listening checks for “Hey Ollie” or “Ollie” on device while idle and, with Conversation mode enabled, during tasks. It pauses during replies and media playback. Conversation mode allows eight-second follow-ups without a wake phrase. Wake audio stays local. Commands can include names you speak. Optional contact lookup uses your address book locally. Only the selected number and draft are passed to the chosen calling or messaging app. The short recording is sent over HTTPS to the Ollie backend, then processed by Sarvam Saaras for transcription, Sarvam 105B for planning, and Bulbul for spoken replies. The app removes its temporary audio file after the request.

When you ask Ollie to help with another app, Ollie may send a compact snapshot of visible screen controls to its backend so it can identify the next step. Password and OTP fields are redacted when Android exposes those labels. Ollie checks foreground app identity to hide the overlay and stop tasks in recognized banking apps. It does not collect their screen contents. Recognized banking screens or Pause for UPI / Banking stop the bubble and ask Android to disable Ollie screen helper. Only you can turn it back on in Settings.

When you scan a file or image, it is sent over HTTPS to the Ollie backend and Sarvam Document AI for reading, then Sarvam 105B prepares the explanation. Sarvam Document AI keeps uploaded documents and results for 45 days by default. Ollie does not keep a permanent copy of your upload.

Ollie has no advertisements and does not sell personal data. Recent activity titles are stored on this device and can be cleared in Settings. Network services may retain request data according to their published policies."""

private const val termsPolicy = """Ollie is open-source software released under the MIT License. The software is provided without warranty; see the LICENSE file in the project repository.

Ollie can read visible controls and perform steps after you ask it to help. Review the screen and the confirmation prompt before sending messages or posts, or submitting forms. Payments, codes and deletion stay manual. You remain responsible for actions you approve.

Ollie is a general phone helper and does not provide legal, medical, or financial advice. Check important dates, amounts, instructions, and decisions with the original source or a qualified person. Use the app lawfully and only on devices and accounts you are allowed to access."""

private const val accessibilityDisclosure = """Ollie uses Android Accessibility to read the visible controls on your screen and carry out the steps you request. In Show Me mode it highlights the control so you can tap it yourself.

When you request help, a compact snapshot of visible controls may be sent to the Ollie backend and processed by Sarvam to identify the next step. Ollie does not run a background screen-monitoring loop.

You can turn off Ollie screen helper at any time in Android Settings > Accessibility. Optional hands-free mode listens for eight seconds after replies. Tap Stop to end it."""

private const val dataPolicy = """Permission                         Why Ollie asks
READ_CONTACTS                      Finds contacts locally when you opt in.
CALL_PHONE                         Places a phone call after you select and confirm the number.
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
    onPickLanguage: () -> Unit,
    focus: String,
    onFocus: (String) -> Unit,
    result: JSONObject?,
    busy: Boolean,
    status: String,
    onCamera: () -> Unit,
    onUpload: () -> Unit,
    onScreenshot: () -> Unit,
    reading: Boolean,
    onListen: () -> Unit,
) {
    val quickActions = listOf("Explain simply" to "simple", "Dates & amounts" to "dates_amounts", "What next?" to "next_step", "Read aloud" to "read_aloud")
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Scan & Explain", color = Ink, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text("Understand a bill, notice, prescription, letter, screenshot, or product label.", color = Muted, fontSize = 15.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, CardBorder)) {
            Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(enabled = !busy, onClick = onCamera, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp)) {
                        Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(7.dp)); Text("Camera")
                    }
                    OutlinedButton(enabled = !busy, onClick = onUpload, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp)) {
                        Icon(Icons.Default.UploadFile, null); Spacer(Modifier.width(7.dp)); Text("Gallery / PDF")
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    quickActions.forEach { (label, id) -> FilterChip(enabled = !busy, selected = focus == id, onClick = { onFocus(id) }, label = { Text(label) }) }
                }
                TextButton(onClick = onScreenshot, enabled = !busy && !Shield.active) {
                    Text("Explain a screenshot")
                }
                TextButton(onClick = onPickLanguage, enabled = !busy) {
                    Icon(Icons.Default.Language, null, tint = DeepBlue)
                    Spacer(Modifier.width(8.dp))
                    Text("Reply language · ${VoiceOptions.languages[language] ?: "Auto-detect"}", color = DeepBlue)
                }
            }
        }
        if (busy) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Ollie is reading…", color = Muted) }
        else if (result == null || status != "Document explained.") Text(status, color = Muted, fontSize = 13.sp)
        if (result != null) {
            val summary = result.optString("summary")
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, CardBorder)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val heading = when (focus) {
                        "dates_amounts" -> "Dates & amounts"
                        "next_step" -> "What to do next"
                        "read_aloud" -> "Spoken explanation"
                        else -> "Here’s the short version"
                    }
                    Text(heading, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    val next = result.optString("suggested_next_step").takeUnless { it.isBlank() || it == "null" }
                    if (focus == "next_step") Text(next ?: summary, color = Ink)
                    if (focus == "read_aloud") Text(result.optString("spoken_summary", summary), color = Ink)
                    if (focus == "simple") Text(summary, color = Ink)
                    if (focus == "dates_amounts" && result.isNull("amount") && result.isNull("due_date"))
                        Text("No amount or due date detected. Check the original document.", color = Muted)
                    result.optString("amount").takeIf { it.isNotBlank() && it != "null" }?.let { Text("Amount · $it", color = Ink, fontWeight = FontWeight.SemiBold) }
                    result.optString("due_date").takeIf { it.isNotBlank() && it != "null" }?.let { Text("Date · $it", color = Ink, fontWeight = FontWeight.SemiBold) }
                    val points = result.optJSONArray("key_points") ?: JSONArray()
                    for (index in 0 until points.length()) Text("• ${points.optString(index)}", color = Muted)
                    if (focus == "simple" && next != null) {
                        Text("A good next step", color = Ink, fontWeight = FontWeight.Bold)
                        Text(next, color = Muted)
                    }
                    Button(onClick = onListen, shape = RoundedCornerShape(18.dp)) {
                        Text(if (reading) "Stop reading" else "Read aloud")
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun AccessibilityShortcut(enabled: Boolean, onClick: () -> Unit, inset: Boolean = false) {
    Surface(onClick = onClick, color = Color.White, shape = RoundedCornerShape(18.dp), border = if (inset) null else BorderStroke(1.dp, CardBorder)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.Settings, null, tint = DeepBlue)
            Column(Modifier.weight(1f)) {
                Text("Accessibility settings", color = Ink, fontWeight = FontWeight.SemiBold)
                Text("Ollie screen helper · " + if (enabled) "On" else "Off",
                    color = if (enabled) Color(0xFF216A43) else DeepBlue, fontSize = 14.sp)
            }
            Icon(Icons.Default.ChevronRight, null, tint = DeepBlue)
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
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    val limit = (if (mime.startsWith("image/")) 24 else 10) * 1024 * 1024
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(16384)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > limit) error("Choose a smaller photo or a PDF under 10 MB.")
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                } ?: error("Could not read selected file")
                if (mime.startsWith("image/") && (uri.authority == context.packageName + ".scans" || mime !in setOf("image/jpeg", "image/png") || bytes.size > 9_000_000)) {
                    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 3000) options.inSampleSize *= 2
                    options.inJustDecodeBounds = false
                    val image = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: error("Choose a clearer JPEG or PDF.")
                    val rotation = runCatching { android.media.ExifInterface(bytes.inputStream()).getAttributeInt("Orientation", 1) }.getOrDefault(1)
                    val degrees = when (rotation) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
                    val upright = Bitmap.createBitmap(image, 0, 0, image.width, image.height, android.graphics.Matrix().apply { postRotate(degrees) }, true)
                    val jpeg = ByteArrayOutputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 90, it); it.toByteArray() }
                    upright.recycle()
                    if (image !== upright) image.recycle()
                    Triple("scan.jpg", "image/jpeg", jpeg)
                } else Triple(when (mime) {
                    "application/pdf" -> "scan.pdf"
                    "image/jpeg" -> "scan.jpg"
                    "image/png" -> "scan.png"
                    else -> name
                }, mime, bytes)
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

private fun friendlyBackendError(error: Throwable): String {
    val message = error.message.orEmpty()
    val detail = message.takeIf { it.startsWith("Backend returned HTTP ") }
        ?.substringAfter(": ").orEmpty()
    return when {
        message.contains("429") -> "Too many requests. Wait a minute before retrying."
        message.contains("413") -> "Choose a file smaller than 10 MB."
        message.contains("502") -> detail.ifBlank { "Processing failed. For scans, try a clear, well-lit photo or a PDF." }
        message.contains("503") -> detail.ifBlank { "Service unavailable. Please retry shortly." }
        detail.isNotBlank() -> detail
        else -> "Ollie couldn’t finish that request. Please try again."
    }
}

private fun isAccessibilityEnabled(context: Context) = ollieAccessibilitySetting(context) == true

private fun ollieAccessibilitySetting(context: Context): Boolean? = runCatching {
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    val component = android.content.ComponentName(context, OllieAccessibilityService::class.java)
    val listed = enabled.orEmpty().split(':').any { android.content.ComponentName.unflattenFromString(it) == component }
    listed || context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
        .getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { android.content.ComponentName.unflattenFromString(it.id) == component }
}.getOrNull()
