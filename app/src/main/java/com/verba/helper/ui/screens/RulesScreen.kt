package com.verba.helper.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.verba.helper.model.HelperRule
import com.verba.helper.model.RuleBlock
import com.verba.helper.ui.theme.VerbaColors

@Composable
fun RulesScreen(
    blocks: List<RuleBlock>,
    isUpdating: Boolean,
    onUpdateFromGitHub: () -> Unit,
    onUpsertRule: (blockId: String, oldRuleId: String?, rule: HelperRule) -> Unit,
    onDeleteRule: (blockId: String, ruleId: String) -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var selectedBlockId by remember { mutableStateOf<String?>(null) }
    var punishmentFilter by remember { mutableStateOf("Усі") }

    var editingPair by remember { mutableStateOf<Pair<String, HelperRule?>?>(null) }

    val filters = listOf("Усі", "Попередження", "Догана / Бан", "Jail", "Мут")

    val filtered = remember(blocks, query, selectedBlockId, punishmentFilter) {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        blocks
            .filter { selectedBlockId == null || it.id == selectedBlockId }
            .flatMap { b -> b.rules.map { r -> b to r } }
            .filter { (b, r) ->
                val textOk = words.isEmpty() || words.all { w ->
                    "${r.id} ${r.t} ${r.p.orEmpty()} ${r.sec.orEmpty()} ${b.name}".contains(w, ignoreCase = true)
                }
                val p = r.p.orEmpty().lowercase()
                val punOk = when (punishmentFilter) {
                    "Попередження" -> p.contains("поперед") || p.contains("варн") || p.contains("warn")
                    "Догана / Бан" -> p.contains("доган") || p.contains("бан") || p.contains("ban") || p.contains("зняття")
                    "Jail" -> p.contains("jail") || p.contains("деморган") || p.contains("кпз")
                    "Мут" -> p.contains("мут") || p.contains("mute")
                    else -> true
                }
                textOk && punOk
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Top action row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Пошук правил або ID...", fontSize = 13.5.sp) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onUpdateFromGitHub,
                enabled = !isUpdating
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Оновити з GitHub", tint = VerbaColors.Ice)
            }
            FilledTonalIconButton(
                onClick = {
                    val defaultBlock = selectedBlockId ?: blocks.firstOrNull()?.id.orEmpty()
                    if (defaultBlock.isNotBlank()) editingPair = defaultBlock to null
                }
            ) {
                Icon(Icons.Default.Add, contentDescription = "Додати правило")
            }
        }

        // Category chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedBlockId == null,
                onClick = { selectedBlockId = null },
                label = { Text("Усі розділи", fontSize = 12.sp) }
            )
            blocks.forEach { block ->
                FilterChip(
                    selected = selectedBlockId == block.id,
                    onClick = { selectedBlockId = if (selectedBlockId == block.id) null else block.id },
                    label = { Text("${block.icon} ${block.name}", fontSize = 12.sp) }
                )
            }
        }

        // Punishment chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            filters.forEach { f ->
                FilterChip(
                    selected = punishmentFilter == f,
                    onClick = { punishmentFilter = f },
                    label = { Text(f, fontSize = 12.sp) }
                )
            }
        }

        Text(
            "Знайдено правил: ${filtered.size}",
            color = VerbaColors.TextMuted,
            fontSize = 12.sp
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filtered, key = { "${it.first.id}_${it.second.id}_${it.second.t.hashCode()}" }) { (block, rule) ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = VerbaColors.Panel),
                    border = BorderStroke(1.dp, VerbaColors.Line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(13.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${rule.id} · ${block.name}",
                                color = VerbaColors.Ice,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Row {
                                IconButton(
                                    onClick = {
                                        val txt = "${rule.id}: ${rule.t}" +
                                            (rule.p?.takeIf { it.isNotBlank() }?.let { "\nСтягнення: $it" } ?: "")
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Rule", txt))
                                        Toast.makeText(context, "Скопійовано", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.ContentCopy, null, tint = VerbaColors.IceBright, modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { editingPair = block.id to rule },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.Edit, null, tint = VerbaColors.TextMuted, modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { onDeleteRule(block.id, rule.id) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.Delete, null, tint = VerbaColors.Danger, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(rule.t, color = VerbaColors.TextMain, fontSize = 14.sp, lineHeight = 19.sp)
                        if (!rule.p.isNullOrBlank()) {
                            Spacer(Modifier.height(5.dp))
                            Text("Стягнення: ${rule.p}", color = VerbaColors.Gold, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                        if (!rule.n.isNullOrBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text("Примітка: ${rule.n}", color = VerbaColors.TextMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    editingPair?.let { (blockId, existing) ->
        RuleEditorDialog(
            blocks = blocks,
            initialBlockId = blockId,
            existing = existing,
            onDismiss = { editingPair = null },
            onSave = { targetBlockId, rule ->
                onUpsertRule(targetBlockId, existing?.id, rule)
                editingPair = null
            }
        )
    }
}

@Composable
private fun RuleEditorDialog(
    blocks: List<RuleBlock>,
    initialBlockId: String,
    existing: HelperRule?,
    onDismiss: () -> Unit,
    onSave: (blockId: String, HelperRule) -> Unit
) {
    var blockId by remember { mutableStateOf(initialBlockId) }
    var idText by remember { mutableStateOf(existing?.id ?: "") }
    var bodyText by remember { mutableStateOf(existing?.t ?: "") }
    var punText by remember { mutableStateOf(existing?.p ?: "") }
    var noteText by remember { mutableStateOf(existing?.n ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VerbaColors.Panel,
        title = { Text(if (existing == null) "Нове правило" else "Редагувати правило", color = VerbaColors.Ice) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (existing == null && blocks.isNotEmpty()) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        blocks.forEach { b ->
                            FilterChip(
                                selected = blockId == b.id,
                                onClick = { blockId = b.id },
                                label = { Text(b.name, fontSize = 11.sp) }
                            )
                        }
                    }
                }
                OutlinedTextField(value = idText, onValueChange = { idText = it }, label = { Text("Номер (напр. 2.1.1)") }, singleLine = true)
                OutlinedTextField(value = bodyText, onValueChange = { bodyText = it }, label = { Text("Текст правила") }, minLines = 2)
                OutlinedTextField(value = punText, onValueChange = { punText = it }, label = { Text("Стягнення (необов'язково)") }, singleLine = true)
                OutlinedTextField(value = noteText, onValueChange = { noteText = it }, label = { Text("Примітка (необов'язково)") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (idText.isNotBlank() && bodyText.isNotBlank()) {
                        onSave(
                            blockId,
                            HelperRule(
                                id = idText.trim(),
                                t = bodyText.trim(),
                                p = punText.trim().ifBlank { null },
                                n = noteText.trim().ifBlank { null },
                                sec = existing?.sec
                            )
                        )
                    }
                }
            ) { Text("Зберегти") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Скасувати") }
        }
    )
}
