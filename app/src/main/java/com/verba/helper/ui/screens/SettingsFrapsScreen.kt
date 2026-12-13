package com.verba.helper.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.verba.helper.model.AppSettings
import com.verba.helper.model.RecordedClip
import com.verba.helper.model.RuleBlock
import com.verba.helper.service.AiAssistantService
import com.verba.helper.service.FrapsRecorder
import com.verba.helper.ui.ProjectionPermissionActivity
import com.verba.helper.ui.VerbaOverlayServiceActions
import com.verba.helper.ui.theme.VerbaColors
import kotlinx.coroutines.launch

@Composable
fun SettingsFrapsScreen(
    settings: AppSettings,
    blocks: List<RuleBlock>,
    isRecording: Boolean,
    isUpdatingRules: Boolean,
    onUpdateSettings: (AppSettings) -> Unit,
    onUpdateRulesNow: () -> Unit,
    onResetDefaults: () -> Unit,
    onRequestMicPermission: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var clips by remember { mutableStateOf(FrapsRecorder.listClips(context)) }

    var groqKey by remember(settings.groqApiKey) { mutableStateOf(settings.groqApiKey) }
    var aiPrompt by remember { mutableStateOf("") }
    var aiReply by remember { mutableStateOf("") }
    var aiLoading by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Fraps Section
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = VerbaColors.Panel),
            border = BorderStroke(1.dp, VerbaColors.Line)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Фрапс · Запис екрана", color = VerbaColors.Ice, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Відео зберігаються у папку Movies/VerbaHelper", color = VerbaColors.TextMuted, fontSize = 12.sp)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (isRecording) {
                                VerbaOverlayServiceActions.stopFraps(context)
                            } else {
                                context.startActivity(Intent(context, ProjectionPermissionActivity::class.java))
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRecording) VerbaColors.Danger else VerbaColors.Ice,
                            contentColor = if (isRecording) VerbaColors.TextMain else VerbaColors.Bg
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isRecording) "■ Зупинити запис" else "● Почати запис")
                    }
                    OutlinedButton(onClick = { clips = FrapsRecorder.listClips(context) }) {
                        Text("Оновити список")
                    }
                }

                Text("FPS запису", color = VerbaColors.TextMain, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 60).forEach { fps ->
                        FilterChip(
                            selected = settings.recordingFps == fps,
                            onClick = { onUpdateSettings(settings.copy(recordingFps = fps)) },
                            label = { Text("$fps FPS") }
                        )
                    }
                }

                Text("Бітрейт відео", color = VerbaColors.TextMain, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(8, 12, 20).forEach { mbps ->
                        FilterChip(
                            selected = settings.recordingBitrateMbps == mbps,
                            onClick = { onUpdateSettings(settings.copy(recordingBitrateMbps = mbps)) },
                            label = { Text("$mbps Мбіт/с") }
                        )
                    }
                }

                SwitchRow(
                    title = "Запис мікрофона",
                    subtitle = "Захоплення голосу під час фрапсу",
                    checked = settings.recordMicAudio,
                    onCheckedChange = { enabled ->
                        if (enabled) onRequestMicPermission()
                        onUpdateSettings(settings.copy(recordMicAudio = enabled))
                    }
                )

                if (clips.isNotEmpty()) {
                    HorizontalDivider(color = VerbaColors.Line)
                    Text("Останні записи (${clips.size}):", color = VerbaColors.IceBright, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    clips.take(5).forEach { clip ->
                        ClipRow(clip) {
                            runCatching {
                                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(clip.uriString), "video/mp4")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(viewIntent)
                            }
                        }
                    }
                }
            }
        }

        // AI Assistant Section
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = VerbaColors.Panel),
            border = BorderStroke(1.dp, VerbaColors.Line)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ШІ-помічник (Groq)", color = VerbaColors.Ice, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = groqKey,
                    onValueChange = { groqKey = it },
                    label = { Text("Groq API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { onUpdateSettings(settings.copy(groqApiKey = groqKey.trim())) }
                ) { Text("Зберегти ключ") }

                OutlinedTextField(
                    value = aiPrompt,
                    onValueChange = { aiPrompt = it },
                    label = { Text("Опишіть ситуацію або запитайте правило") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (aiPrompt.isNotBlank() && !aiLoading) {
                            aiLoading = true
                            scope.launch {
                                aiReply = runCatching {
                                    AiAssistantService().ask(groqKey, aiPrompt, blocks)
                                }.getOrElse { "Помилка: ${it.message}" }
                                aiLoading = false
                            }
                        }
                    },
                    enabled = !aiLoading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (aiLoading) "Аналіз..." else "Запитати ШІ")
                }
                if (aiReply.isNotBlank()) {
                    Text(aiReply, color = VerbaColors.TextMain, fontSize = 13.5.sp, lineHeight = 19.sp)
                }
            }
        }

        // GitHub Updates & About
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = VerbaColors.Panel),
            border = BorderStroke(1.dp, VerbaColors.Line)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("База правил та Про додаток", color = VerbaColors.Ice, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Стан: ${settings.lastUpdateText}", color = VerbaColors.TextMuted, fontSize = 12.5.sp)
                SwitchRow(
                    title = "Автооновлення правил при старті",
                    subtitle = "Перевіряє репозиторій GitHub при запуску APK",
                    checked = settings.autoUpdateRules,
                    onCheckedChange = { onUpdateSettings(settings.copy(autoUpdateRules = it)) }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onUpdateRulesNow, enabled = !isUpdatingRules, modifier = Modifier.weight(1f)) {
                        Text(if (isUpdatingRules) "Оновлення..." else "Оновити з GitHub")
                    }
                    OutlinedButton(onClick = onResetDefaults) {
                        Text("Скинути базу")
                    }
                }
                Text(
                    "Verba Helper Android · Verba Online · Розробник оригіналу: Artem_Furry (@bortovt)",
                    color = VerbaColors.TextMuted,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun ClipRow(clip: RecordedClip, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(clip.name, color = VerbaColors.TextMain, fontSize = 13.sp, maxLines = 1)
            val mb = clip.sizeBytes / (1024f * 1024f)
            Text(String.format("%.1f МБ", mb), color = VerbaColors.TextMuted, fontSize = 11.5.sp)
        }
        TextButton(onClick = onOpen) { Text("Відкрити") }
    }
}
