package com.verba.helper.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.verba.helper.model.AppSettings
import com.verba.helper.ui.theme.VerbaColors

@Composable
fun HomeScreen(
    isOverlayRunning: Boolean,
    isRecording: Boolean,
    hasOverlayPermission: Boolean,
    rulesCount: Int,
    blocksCount: Int,
    templatesCount: Int,
    settings: AppSettings,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onApplyOverlayStyle: () -> Unit
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Hero Start Card
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = VerbaColors.Panel),
            border = BorderStroke(1.dp, VerbaColors.BorderIce),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .background(
                        Brush.verticalGradient(
                            listOf(VerbaColors.Panel2, VerbaColors.Panel)
                        )
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "❄ VERBA HELPER",
                    color = VerbaColors.Ice,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Мобільний хелпер адміністратора поверх SAMP. Запустіть оверлей перед входом у гру — у швидкому меню будуть Шаблони, Правила та Фрапс.",
                    color = VerbaColors.TextMuted,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )

                if (!hasOverlayPermission) {
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        },
                        border = BorderStroke(1.dp, VerbaColors.Gold),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text(
                            "Надати дозвіл «Поверх інших додатків»",
                            color = VerbaColors.Gold,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Button(
                    onClick = {
                        if (isOverlayRunning) onStopOverlay() else onStartOverlay()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isOverlayRunning) VerbaColors.Danger else VerbaColors.Ice,
                        contentColor = if (isOverlayRunning) VerbaColors.TextMain else VerbaColors.Bg
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) {
                    Icon(
                        imageVector = if (isOverlayRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isOverlayRunning) "Зупинити Verba Helper" else "Старт Verba Helper",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    StatusPill("Оверлей", if (isOverlayRunning) "Активний" else "Вимкнено", isOverlayRunning)
                    StatusPill("Фрапс", if (isRecording) "Запис..." else "Готовий", isRecording)
                    StatusPill("База", "$rulesCount прав. / $templatesCount шаб.", true)
                }
            }
        }

        // Overlay Appearance Settings
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = VerbaColors.Panel),
            border = BorderStroke(1.dp, VerbaColors.Line),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Налаштування швидкого меню (оверлею)",
                    color = VerbaColors.IceBright,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )

                SliderSetting(
                    label = "Ширина меню: ${(settings.overlayWidthPercent * 100).toInt()}%",
                    value = settings.overlayWidthPercent,
                    range = 0.65f..0.96f,
                    onValueChange = { onUpdateSettings(settings.copy(overlayWidthPercent = it)) },
                    onFinish = onApplyOverlayStyle
                )

                SliderSetting(
                    label = "Висота меню: ${(settings.overlayHeightPercent * 100).toInt()}%",
                    value = settings.overlayHeightPercent,
                    range = 0.50f..0.88f,
                    onValueChange = { onUpdateSettings(settings.copy(overlayHeightPercent = it)) },
                    onFinish = onApplyOverlayStyle
                )

                SliderSetting(
                    label = "Прозорість фону: ${(settings.overlayOpacity * 100).toInt()}%",
                    value = settings.overlayOpacity,
                    range = 0.70f..1.0f,
                    onValueChange = { onUpdateSettings(settings.copy(overlayOpacity = it)) },
                    onFinish = onApplyOverlayStyle
                )

                SliderSetting(
                    label = "Розмір плаваючої кнопки: ${String.format("%.1fx", settings.floatingPillScale)}",
                    value = settings.floatingPillScale,
                    range = 0.8f..1.35f,
                    onValueChange = { onUpdateSettings(settings.copy(floatingPillScale = it)) },
                    onFinish = onApplyOverlayStyle
                )

                SwitchRow(
                    title = "Згортати меню після копіювання",
                    subtitle = "Одразу повертає у гру після тапу по шаблону/правилу",
                    checked = settings.autoCollapseOnCopy,
                    onCheckedChange = { onUpdateSettings(settings.copy(autoCollapseOnCopy = it)) }
                )

                SwitchRow(
                    title = "Легкий режим (без сніжинок)",
                    subtitle = "Менше навантаження на телефон під час гри",
                    checked = settings.liteMode,
                    onCheckedChange = {
                        onUpdateSettings(settings.copy(liteMode = it))
                        onApplyOverlayStyle()
                    }
                )

                SwitchRow(
                    title = "Звуки інтерфейсу",
                    subtitle = "Кришталеві UI-звуки при натисканні та копіюванні",
                    checked = settings.uiSounds,
                    onCheckedChange = { onUpdateSettings(settings.copy(uiSounds = it)) }
                )
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, value: String, active: Boolean) {
    Column(
        modifier = Modifier
            .background(VerbaColors.Panel2, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Text(label, color = VerbaColors.TextMuted, fontSize = 11.sp)
        Text(
            value,
            color = if (active) VerbaColors.Ice else VerbaColors.TextMain,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SliderSetting(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onFinish: () -> Unit
) {
    Column {
        Text(label, color = VerbaColors.TextMain, fontSize = 13.sp)
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onFinish,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = VerbaColors.Ice,
                activeTrackColor = VerbaColors.Ice
            )
        )
    }
}

@Composable
fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = VerbaColors.TextMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = VerbaColors.TextMuted, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = VerbaColors.Bg,
                checkedTrackColor = VerbaColors.Ice
            )
        )
    }
}
