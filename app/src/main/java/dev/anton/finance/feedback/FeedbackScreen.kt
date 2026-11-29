package dev.anton.finance.feedback

import android.content.ActivityNotFoundException
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.launch
import dev.anton.finance.R
import dev.anton.finance.wallet.AppSettings

/** Dictation languages: tag for the recognizer and the name shown. */
private val SPEECH = listOf("en-US" to "English", "ru-RU" to "Русский", "sr-RS" to "Srpski")

/**
 * Feedback: say or type the problem, then it opens the user's email app with everything filled in.
 * Dictation uses the phone's speech recognition service ([Dictation]); microphone permission is asked on first use.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackScreen(settings: AppSettings, language: String, onBack: () -> Unit) {
    val context = LocalContext.current
    // TextFieldValue, so the cursor can be put after dictated text (the user may go on talking or typing).
    var field by rememberSaveable(stateSaver = androidx.compose.ui.text.input.TextFieldValue.Saver) {
        mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))
    }
    var speechLang by rememberSaveable {
        val lang = language.ifEmpty { java.util.Locale.getDefault().language }.substringBefore('-')
        mutableStateOf(SPEECH.firstOrNull { it.first.startsWith(lang) }?.first ?: SPEECH[0].first)
    }
    var left by rememberSaveable { mutableIntStateOf(Feedback.left(settings.feedbackMonth, settings.feedbackCount)) }

    val noSpeech = stringResource(R.string.feedback_no_speech)
    val micDenied = stringResource(R.string.feedback_mic_denied)
    val empty = stringResource(R.string.feedback_empty)
    val limitReached = stringResource(R.string.feedback_limit_reached, Feedback.MONTHLY_LIMIT)
    val noEmailApp = stringResource(R.string.feedback_no_email_app)
    val subject = stringResource(R.string.feedback_subject)
    val prompt = stringResource(R.string.feedback_speak_prompt)

    var listening by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    val dictation = remember { Dictation(context) }
    DisposableEffect(Unit) { onDispose { dictation.destroy() } }
    val errorText = speechErrorText()
    fun startListening() {
        partial = ""
        listening = true
        dictation.start(
            speechLang,
            onPartial = { partial = it },
            onText = { said ->
                val joined = if (field.text.isBlank()) said else field.text.trimEnd() + " " + said
                field = androidx.compose.ui.text.input.TextFieldValue(joined, androidx.compose.ui.text.TextRange(joined.length))
            },
            onEnd = { listening = false; partial = "" },
            onError = { code -> Toast.makeText(context, errorText(code), Toast.LENGTH_LONG).show() },
        )
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListening() else Toast.makeText(context, micDenied, Toast.LENGTH_LONG).show()
    }
    // Pictures to attach (screenshots of a bug, a notification to learn); kept as strings to survive rotation.
    var pictures by rememberSaveable { mutableStateOf(listOf<String>()) }
    val pickPictures = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(Feedback.MAX_PICTURES),
    ) { uris -> pictures = (pictures + uris.map { it.toString() }).distinct().take(Feedback.MAX_PICTURES) }
    val sendScope = androidx.compose.runtime.rememberCoroutineScope()

    fun send() {
        when {
            field.text.isBlank() && pictures.isEmpty() -> Toast.makeText(context, empty, Toast.LENGTH_SHORT).show()
            left <= 0 -> Toast.makeText(context, limitReached, Toast.LENGTH_LONG).show()
            else -> sendScope.launch { try {
                val body = Feedback.body(field.text, language)
                val attached = if (pictures.isEmpty()) emptyList()
                else Feedback.preparePictures(context, pictures.map(android.net.Uri::parse))
                context.startActivity(
                    if (attached.isEmpty()) Feedback.intent(subject, body)
                    else Feedback.intentWithPictures(context, subject, body, attached),
                )
                field = androidx.compose.ui.text.input.TextFieldValue("")
                pictures = emptyList()
                // Counted when the email app opens: GdePare can't see whether the letter was sent.
                val month = Feedback.monthKey()
                val used = if (settings.feedbackMonth == month) settings.feedbackCount else 0
                settings.feedbackMonth = month
                settings.feedbackCount = used + 1
                left = Feedback.left(month, used + 1)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, noEmailApp, Toast.LENGTH_LONG).show()
            } }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feedback)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = { TextButton(onClick = ::send) { Text(stringResource(R.string.feedback_send)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.feedback_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SPEECH.forEach { (tag, name) ->
                    FilterChip(selected = speechLang == tag, onClick = { speechLang = tag; dictation.setLanguage(tag) }, label = { Text(name) })
                }
            }
            Button(
                onClick = {
                    when {
                        listening -> dictation.stop()
                        !android.speech.SpeechRecognizer.isRecognitionAvailable(context) ->
                            Toast.makeText(context, noSpeech, Toast.LENGTH_LONG).show()
                        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED -> startListening()
                        else -> micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (listening) "■  " + stringResource(R.string.feedback_stop) else "🎤  " + stringResource(R.string.feedback_speak)) }
            if (listening) {
                Text(
                    partial.ifBlank { stringResource(R.string.feedback_listening) },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            OutlinedTextField(
                value = field,
                onValueChange = { field = it },
                label = { Text(stringResource(R.string.feedback_text)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp),
            )
            // Pictures: thumbnails with ✕, and the button to add more.
            if (pictures.isNotEmpty()) {
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(pictures.size) { i ->
                        androidx.compose.foundation.layout.Box {
                            Thumbnail(pictures[i])
                            androidx.compose.material3.SmallFloatingActionButton(
                                onClick = { pictures = pictures - pictures[i] },
                                modifier = Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(2.dp)
                                    .size(28.dp),
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) { Text("✕", style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                }
            }
            if (pictures.size < Feedback.MAX_PICTURES) {
                androidx.compose.material3.OutlinedButton(
                    onClick = {
                        pickPictures.launch(
                            androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("🖼️  " + stringResource(R.string.feedback_add_pictures, pictures.size, Feedback.MAX_PICTURES)) }
            }
            if (pictures.isNotEmpty()) {
                Text(
                    stringResource(R.string.feedback_pictures_privacy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                stringResource(R.string.feedback_left, left, Feedback.MONTHLY_LIMIT),
                style = MaterialTheme.typography.bodySmall,
                color = if (left > 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
            Text(
                stringResource(R.string.feedback_privacy, Feedback.ADDRESS),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = ::send, modifier = Modifier.fillMaxWidth(), enabled = true) {
                Text(stringResource(R.string.feedback_send))
            }
        }
    }
}

@Composable
private fun speechErrorText(): (Int) -> String {
    val noMatch = stringResource(R.string.feedback_speech_no_match)
    val lang = stringResource(R.string.feedback_speech_lang)
    val network = stringResource(R.string.feedback_speech_network)
    val mic = stringResource(R.string.feedback_mic_denied)
    val other = stringResource(R.string.feedback_speech_error)
    return { code ->
        when (code) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> noMatch
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> lang
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> network
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> mic
            else -> other.replace("%1\$s", code.toString())
        }
    }
}

/** A small preview of a picked picture (decoded small, off the main thread). */
@Composable
private fun Thumbnail(uri: String) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    androidx.compose.runtime.LaunchedEffect(uri) {
        bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                context.contentResolver.loadThumbnail(android.net.Uri.parse(uri), android.util.Size(240, 240), null).asImageBitmap()
            }.getOrNull()
        }
    }
    androidx.compose.material3.Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.size(96.dp),
    ) {
        bitmap?.let {
            androidx.compose.foundation.Image(
                it, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.size(96.dp),
            )
        }
    }
}
