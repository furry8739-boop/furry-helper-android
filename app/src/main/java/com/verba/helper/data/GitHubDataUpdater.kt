package com.verba.helper.data

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.verba.helper.model.ReportTemplate
import com.verba.helper.model.RuleBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.ScriptableObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateResult(
    val updated: Boolean,
    val commit: String,
    val message: String
)

class GitHubDataUpdater(private val repository: DataRepository) {

    private val gson = Gson()

    suspend fun checkAndUpdate(force: Boolean = false): UpdateResult = withContext(Dispatchers.IO) {
        val currentCommit = repository.settings.value.lastDataCommit
        try {
            val repoJson = JsonParser.parseString(
                httpGet("https://api.github.com/repos/$OWNER/$REPO")
            ).asJsonObject
            val branch = repoJson.get("default_branch")?.asString ?: "main"

            val commitJson = JsonParser.parseString(
                httpGet("https://api.github.com/repos/$OWNER/$REPO/commits/${branch}")
            ).asJsonObject
            val commit = commitJson.get("sha")?.asString.orEmpty()

            if (!force && currentCommit.isNotBlank() && currentCommit.equals(commit, ignoreCase = true)) {
                return@withContext UpdateResult(false, commit, "Правила вже актуальні.")
            }

            val treeJson = JsonParser.parseString(
                httpGet("https://api.github.com/repos/$OWNER/$REPO/git/trees/$branch?recursive=1")
            ).asJsonObject
            val treeArray = treeJson.getAsJsonArray("tree")
            val allPaths = treeArray.mapNotNull { el ->
                val obj = el.asJsonObject
                if (obj.get("type")?.asString == "blob") obj.get("path")?.asString else null
            }

            val dataPrefix = when {
                allPaths.any { it.equals("data/_h.js", ignoreCase = true) } -> "data/"
                allPaths.any { it.equals("admin-helper/data/_h.js", ignoreCase = true) } -> "admin-helper/data/"
                else -> ""
            }
            if (dataPrefix.isEmpty()) {
                return@withContext UpdateResult(false, currentCommit, "У репозиторії не знайдено папку data з _h.js.")
            }

            val scriptPaths = allPaths
                .filter { it.startsWith(dataPrefix, ignoreCase = true) && it.endsWith(".js", ignoreCase = true) }
                .filter { path ->
                    val name = path.substringAfterLast('/')
                    name.equals("_h.js", ignoreCase = true) ||
                        name.equals("templates.js", ignoreCase = true) ||
                        (name.startsWith("rules-", ignoreCase = true) && name.endsWith(".js", ignoreCase = true))
                }
                .sortedWith(compareBy<String> { path ->
                    val name = path.substringAfterLast('/')
                    when {
                        name.equals("_h.js", ignoreCase = true) -> 0
                        name.equals("templates.js", ignoreCase = true) -> 2
                        else -> 1
                    }
                }.thenBy { it.lowercase() })
                .take(32)

            val scripts = linkedMapOf<String, String>()
            for (path in scriptPaths) {
                val rawUrl = "https://raw.githubusercontent.com/$OWNER/$REPO/$branch/$path"
                val content = httpGet(rawUrl)
                if (content.length > 1_000_000) {
                    throw IllegalStateException("Файл $path завеликий для оновлення.")
                }
                scripts[path.substringAfterLast('/')] = content
            }

            val (blocks, templates) = convertJavaScriptData(scripts)
            if (blocks.isEmpty() || blocks.sumOf { it.rules.size } == 0) {
                throw IllegalStateException("Віддалена папка data не містить валідних правил.")
            }

            repository.saveBlocks(blocks)
            if (templates.isNotEmpty()) {
                repository.saveTemplates(templates)
            }
            val msg = "Оновлено ${blocks.sumOf { it.rules.size }} правил у ${blocks.size} розділах."
            repository.saveSettings(
                repository.settings.value.copy(
                    lastDataCommit = commit,
                    lastUpdateText = msg
                )
            )
            UpdateResult(true, commit, msg)
        } catch (ex: Exception) {
            UpdateResult(false, currentCommit, "Помилка оновлення: ${ex.message ?: "немає мережі"}. Локальний кеш збережено.")
        }
    }

    private fun convertJavaScriptData(scripts: Map<String, String>): Pair<List<RuleBlock>, List<ReportTemplate>> {
        val helperJs = scripts["_h.js"] ?: throw IllegalStateException("Відсутній _h.js")
        val rhino = RhinoContext.enter()
        return try {
            rhino.optimizationLevel = -1
            rhino.languageVersion = RhinoContext.VERSION_ES6
            val scope: ScriptableObject = rhino.initStandardObjects()
            rhino.evaluateString(scope, "var window = {};", "init", 1, null)
            rhino.evaluateString(scope, helperJs, "_h.js", 1, null)
            rhino.evaluateString(scope, "var mk = window.mk;", "mk", 1, null)

            for ((name, code) in scripts) {
                if (!name.equals("_h.js", ignoreCase = true)) {
                    rhino.evaluateString(scope, code, name, 1, null)
                }
            }

            val keysJson = rhino.evaluateString(
                scope,
                "JSON.stringify(Object.keys(window).filter(function(k){return /^R_/.test(k);}))",
                "keys",
                1,
                null
            ).toString()

            val keysType = object : TypeToken<List<String>>() {}.type
            val keys: List<String> = gson.fromJson(keysJson, keysType) ?: emptyList()

            val blocks = mutableListOf<RuleBlock>()
            for (key in keys) {
                val blockJson = rhino.evaluateString(
                    scope,
                    "JSON.stringify(window[${gson.toJson(key)}])",
                    key,
                    1,
                    null
                ).toString()
                val block = gson.fromJson(blockJson, RuleBlock::class.java)
                if (block != null && block.id.isNotBlank() && block.rules.isNotEmpty()) {
                    blocks.add(block)
                }
            }

            val tplJson = rhino.evaluateString(
                scope,
                "JSON.stringify(window.TPL_DEFAULT || [])",
                "tpl",
                1,
                null
            ).toString()
            val tplType = object : TypeToken<List<ReportTemplate>>() {}.type
            val templates: List<ReportTemplate> = gson.fromJson(tplJson, tplType) ?: emptyList()
            blocks to templates
        } finally {
            RhinoContext.exit()
        }
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "VerbaHelperAndroid/1.1")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            body
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val OWNER = "furry8739-boop"
        private const val REPO = "furry-helper"
    }
}
