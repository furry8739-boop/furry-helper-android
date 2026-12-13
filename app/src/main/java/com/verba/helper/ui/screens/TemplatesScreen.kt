package com.verba.helper.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.verba.helper.model.ReportTemplate
import com.verba.helper.ui.theme.VerbaColors

@Composable
fun TemplatesScreen(
    templates: List<ReportTemplate>,
    onAdd: (ReportTemplate) -> Unit,
    onUpdate: (Int, ReportTemplate) -> Unit,
    onDelete: (Int) -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var editingIndex by remember { mutableStateOf<Int?>(null) } // -1 = new

    val indexedFiltered = remember(templates, query) {
        val q = query.trim()
        templates.mapIndexed { idx, tpl -> idx to tpl }
            .filter { (_, tpl) -> q.isBlank() || "${tpl.t} ${tpl.x}".contains(q, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Пошук шаблонів...", fontSize = 13.5.sp) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            )
            FilledTonalIconButton(onClick = { editingIndex = -1 }) {
                Icon(Icons.Default.Add, contentDescription = "Додати шаблон")
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(indexedFiltered) { _, (origIdx, tpl) ->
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
                            Text(tpl.t, color = VerbaColors.Ice, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            Row {
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Template", tpl.x))
                                        Toast.makeText(context, "Шаблон скопійовано", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.ContentCopy, null, tint = VerbaColors.IceBright, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { editingIndex = origIdx }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.Edit, null, tint = VerbaColors.TextMuted, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDelete(origIdx) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.Delete, null, tint = VerbaColors.Danger, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(tpl.x, color = VerbaColors.TextMain, fontSize = 13.5.sp, lineHeight = 18.sp)
                    }
                }
            }
        }
    }

    editingIndex?.let { idx ->
        val existing = templates.getOrNull(idx)
        var title by remember { mutableStateOf(existing?.t ?: "") }
        var body by remember { mutableStateOf(existing?.x ?: "") }

        AlertDialog(
            onDismissRequest = { editingIndex = null },
            containerColor = VerbaColors.Panel,
            title = { Text(if (existing == null) "Новий шаблон" else "Редагувати шаблон", color = VerbaColors.Ice) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Назва шаблону") }, singleLine = true)
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Текст відповіді") }, minLines = 3)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isNotBlank() && body.isNotBlank()) {
                        val item = ReportTemplate(title.trim(), body.trim())
                        if (existing == null) onAdd(item) else onUpdate(idx, item)
                        editingIndex = null
                    }
                }) { Text("Зберегти") }
            },
            dismissButton = {
                TextButton(onClick = { editingIndex = null }) { Text("Скасувати") }
            }
        )
    }
}
