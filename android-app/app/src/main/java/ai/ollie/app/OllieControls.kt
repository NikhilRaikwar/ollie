package ai.ollie.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.util.UUID

@Composable
internal fun LanguagePicker(selected: String, onPick: (String) -> Unit, onClose: () -> Unit) {
    AlertDialog(onDismissRequest = onClose, title = { Text("Reply language") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Choose a language for voice replies and scans. Auto-detect follows your speech.")
                VoiceOptions.languages.forEach { (code, label) ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(code); onClose() }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected == code, onClick = null)
                        Text(label, Modifier.padding(start = 12.dp))
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = onClose) { Text("Close") } })
}

@Composable
internal fun ConversationControls(language: String, pickLanguage: () -> Unit, revision: Int, onChange: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("ollie_preferences", Context.MODE_PRIVATE)
    val phoneGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
    val enabled = remember(revision, phoneGranted) {
        phoneGranted && prefs.getBoolean("conversation", prefs.getBoolean("follow", false) && !prefs.getBoolean("wake", false))
    }
    var denied by remember { mutableStateOf(false) }
    var explain by remember { mutableStateOf(false) }
    fun save(on: Boolean) {
        prefs.edit().putBoolean("conversation", on).putBoolean("follow", false).apply()
        onChange()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        save(granted)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        HorizontalDivider(color = CardBorder)
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = pickLanguage),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Language, null, tint = DeepBlue)
            Text("Reply language", Modifier.padding(start = 12.dp).weight(1f), color = Ink)
            Text(VoiceOptions.languages[language] ?: "Auto-detect", color = DeepBlue, fontSize = 14.sp)
            Icon(Icons.Default.ExpandMore, null, tint = DeepBlue)
        }
        HorizontalDivider(color = CardBorder)
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Mic, null, tint = DeepBlue)
            Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                Text("Conversation mode", color = Ink)
                Text(if (denied) "Allow phone access to pause during calls." else "Listen for 8 seconds after a reply",
                    color = Muted, fontSize = 12.sp)
            }
            Switch(checked = enabled, onCheckedChange = { if (it) explain = true else save(false) })
        }
    }
    if (explain) AlertDialog(onDismissRequest = { explain = false },
        title = { Text("Keep the conversation going?") },
        text = { Text("After Ollie replies, the microphone can hear anyone nearby for 8 seconds. Spoken commands go to Sarvam AI. Phone access pauses listening during calls. Tap Stop to end a conversation.") },
        confirmButton = { TextButton(onClick = {
            explain = false
            if (phoneGranted) save(true) else permission.launch(Manifest.permission.READ_PHONE_STATE)
        }) { Text("Enable") } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Not now") } })
}

@Composable
internal fun VoiceControls(running: Boolean,
                          revision: Int, onChange: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("ollie_preferences", Context.MODE_PRIVATE)
    val supported = remember { Build.VERSION.SDK_INT >= 31 &&
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false) }
    fun granted(name: String) = ContextCompat.checkSelfPermission(context, name) == PackageManager.PERMISSION_GRANTED
    @Suppress("UNUSED_VARIABLE") val refresh = revision
    val phrase = if (prefs.getBoolean("strict_wake", true)) "Hey Ollie" else "Ollie"
    val enabled = prefs.getBoolean("wake", false) && supported &&
        granted(Manifest.permission.READ_PHONE_STATE) && granted(Manifest.permission.RECORD_AUDIO)
    var explain by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        denied = !granted(Manifest.permission.READ_PHONE_STATE) || !granted(Manifest.permission.RECORD_AUDIO)
        if (!denied) {
            prefs.edit().putBoolean("follow", false).putBoolean("wake", true).apply()
            onChange()
        }
    }
    Surface(color = Color.White, shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = DeepBlue)
                Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                    Text("Say “$phrase”", color = Ink)
                    Text(when {
                        !supported -> "Offline voice unavailable. Tap the bubble."
                        denied -> "Allow microphone and phone access."
                        enabled && !running -> "Wake Ollie once to start"
                        enabled && prefs.getBoolean("conversation", false) -> "Follow up within 8 seconds"
                        enabled -> "Say the name each time"
                        else -> "Talk without tapping"
                    }, color = Muted, fontSize = 12.sp)
                }
                Switch(checked = enabled, enabled = supported, onCheckedChange = {
                    if (it) explain = true
                    else {
                        prefs.edit().putBoolean("wake", false).putBoolean("follow", false).apply()
                        onChange()
                    }
                })
            }
        }
    }
    if (explain) AlertDialog(onDismissRequest = { explain = false },
        title = { Text("Say “$phrase” to start") },
        text = { Text("While awake, Ollie uses your phone’s offline speech recognition to hear its name. Commands go to Sarvam AI. Conversation mode allows 8-second follow-ups without the name. With Conversation mode on, say “Hey Ollie” to interrupt a task. During replies, tap the bubble to interrupt. Voice wake pauses during replies and media playback. Phone access pauses listening during calls. This uses extra battery. Stop Ollie to end listening.") },
        confirmButton = { TextButton(onClick = {
            explain = false
            permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_PHONE_STATE))
        }) { Text("Enable voice wake") } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Not now") } })
}

@Composable
internal fun FeedbackDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    var offerEmail by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf(false) }
    val submission = remember(message) { UUID.randomUUID().toString() }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text(if (sent) "Thanks for helping!" else "Send feedback") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!sent) {
                    Text("Your message goes to the developer by email via Resend. Leave out passwords, PINs and personal details.")
                    OutlinedTextField(value = message, onValueChange = { message = it.take(1500); result = null; offerEmail = false },
                        enabled = !busy, minLines = 4, maxLines = 7, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("What worked? What went wrong?") },
                        supportingText = { Text(message.length.toString() + " / 1500") })
                }
                result?.let { Text(it) }
                if (offerEmail && !busy) {
                    TextButton(onClick = {
                        val email = android.content.Intent(android.content.Intent.ACTION_SENDTO,
                            android.net.Uri.parse("mailto:raikwarnikhil80@gmail.com"))
                            .putExtra(android.content.Intent.EXTRA_SUBJECT, "Ollie Android feedback")
                            .putExtra(android.content.Intent.EXTRA_TEXT, message.trim())
                        runCatching { context.startActivity(email) }.onFailure {
                            result = "No mail app found. You can email raikwarnikhil80@gmail.com."
                        }
                    }) { Text("Review in my email app") }
                }
            }
        }, confirmButton = {
            TextButton(enabled = !busy && (sent || message.trim().length >= 5), onClick = {
                if (sent) onClose()
                else {
                    busy = true
                    BackendClient.feedback(BuildConfig.OLLIE_BACKEND_BASE_URL, message.trim(), submission) { response ->
                        busy = false
                        sent = response.getOrNull()?.optBoolean("accepted") == true
                        val error = response.exceptionOrNull() as? BackendClient.BackendHttpException
                        offerEmail = !sent && error?.status !in listOf(422, 429)
                        result = if (sent) "Your feedback is queued for delivery."
                            else FeedbackStatus.explain(error?.status, error?.detail)

                    }
                }
            }) { Text(if (sent) "Done" else if (busy) "Sending…" else "Send feedback") }
        }, dismissButton = { if (!sent) TextButton(enabled = !busy, onClick = onClose) { Text("Cancel") } })
}
