package com.verba.helper.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import com.verba.helper.model.AppSettings
import com.verba.helper.model.HelperRule
import com.verba.helper.model.ReportTemplate
import com.verba.helper.model.RuleBlock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class DataRepository(private val context: Context) {

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()
    private val dataDir = File(context.filesDir, "data").apply { mkdirs() }
    private val rulesFile = File(dataDir, "rules.json")
    private val templatesFile = File(dataDir, "templates.json")
    private val settingsFile = File(context.filesDir, "settings.json")

    private val _blocks = MutableStateFlow<List<RuleBlock>>(emptyList())
    val blocks: StateFlow<List<RuleBlock>> = _blocks.asStateFlow()

    private val _templates = MutableStateFlow<List<ReportTemplate>>(emptyList())
    val templates: StateFlow<List<ReportTemplate>> = _templates.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    init {
        ensureSeeded()
        reloadAll()
    }

    private fun ensureSeeded() {
        if (!rulesFile.exists()) {
            context.assets.open("rules.json").use { input ->
                rulesFile.writeBytes(input.readBytes())
            }
        }
        if (!templatesFile.exists()) {
            context.assets.open("templates.json").use { input ->
                templatesFile.writeBytes(input.readBytes())
            }
        }
    }

    fun reloadAll() {
        _blocks.value = loadBlocksFromDisk()
        _templates.value = loadTemplatesFromDisk()
        _settings.value = loadSettingsFromDisk()
    }

    private fun loadBlocksFromDisk(): List<RuleBlock> {
        return try {
            val type = object : TypeToken<List<RuleBlock>>() {}.type
            val list: List<RuleBlock>? = gson.fromJson(rulesFile.readText(Charsets.UTF_8), type)
            list?.filter { it.id.isNotBlank() && it.rules.isNotEmpty() } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadTemplatesFromDisk(): List<ReportTemplate> {
        return try {
            val type = object : TypeToken<List<ReportTemplate>>() {}.type
            gson.fromJson<List<ReportTemplate>>(templatesFile.readText(Charsets.UTF_8), type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadSettingsFromDisk(): AppSettings {
        if (!settingsFile.exists()) return AppSettings()
        return try {
            gson.fromJson(settingsFile.readText(Charsets.UTF_8), AppSettings::class.java) ?: AppSettings()
        } catch (_: Exception) {
            AppSettings()
        }
    }

    fun saveSettings(updated: AppSettings) {
        _settings.value = updated
        writeAtomic(settingsFile, gson.toJson(updated))
    }

    fun saveBlocks(updated: List<RuleBlock>) {
        val clean = updated.filter { it.id.isNotBlank() }
        _blocks.value = clean
        writeAtomic(rulesFile, gson.toJson(clean))
    }

    fun upsertRule(blockId: String, oldRuleId: String?, newRule: HelperRule) {
        val updated = _blocks.value.map { block ->
            if (block.id != blockId) return@map block
            val mutable = block.rules.toMutableList()
            val idx = if (oldRuleId != null) mutable.indexOfFirst { it.id == oldRuleId } else -1
            if (idx >= 0) {
                mutable[idx] = newRule
            } else {
                mutable.add(0, newRule)
            }
            block.copy(rules = mutable)
        }
        saveBlocks(updated)
    }

    fun deleteRule(blockId: String, ruleId: String) {
        val updated = _blocks.value.map { block ->
            if (block.id != blockId) block
            else block.copy(rules = block.rules.filterNot { it.id == ruleId })
        }
        saveBlocks(updated)
    }

    fun saveTemplates(updated: List<ReportTemplate>) {
        _templates.value = updated
        writeAtomic(templatesFile, gson.toJson(updated))
    }

    fun addTemplate(template: ReportTemplate) {
        saveTemplates(_templates.value + template)
    }

    fun updateTemplate(index: Int, template: ReportTemplate) {
        val list = _templates.value.toMutableList()
        if (index in list.indices) {
            list[index] = template
            saveTemplates(list)
        }
    }

    fun deleteTemplate(index: Int) {
        val list = _templates.value.toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            saveTemplates(list)
        }
    }

    fun resetToBundledDefaults() {
        context.assets.open("rules.json").use { rulesFile.writeBytes(it.readBytes()) }
        context.assets.open("templates.json").use { templatesFile.writeBytes(it.readBytes()) }
        reloadAll()
    }

    private fun writeAtomic(target: File, content: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    companion object {
        @Volatile
        private var instance: DataRepository? = null

        fun get(context: Context): DataRepository {
            return instance ?: synchronized(this) {
                instance ?: DataRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
