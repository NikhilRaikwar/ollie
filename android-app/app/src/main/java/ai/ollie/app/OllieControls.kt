package ai.ollie.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
internal fun ReplyLanguageControl(language: String, pickLanguage: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        HorizontalDivider(color = CardBorder)
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = pickLanguage),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Language, null, tint = DeepBlue)
            Text("Reply language", Modifier.padding(start = 12.dp).weight(1f), color = Ink)
            Text(VoiceOptions.languages[language] ?: "Auto-detect", color = DeepBlue, fontSize = 14.sp)
            Icon(Icons.Default.ExpandMore, null, tint = DeepBlue)
        }
    }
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
