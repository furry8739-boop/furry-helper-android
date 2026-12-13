package com.verba.helper.service

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.verba.helper.model.HelperRule
import com.verba.helper.model.RuleBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

class AiAssistantService {

    private val gson = Gson()

    suspend fun ask(apiKey: String, question: String, blocks: List<RuleBlock>): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            throw IllegalStateException("Спочатку збережіть Groq API key у налаштуваннях ШІ.")
        }

        val relevant = findRelevantRules(question, blocks)
        val ruleLookup = blocks
            .flatMap { block -> block.rules.map { rule -> block to rule } }
            .groupBy { it.second.id.lowercase() }

        val payloadMap = mapOf(
            "model" to MODEL,
            "temperature" to 0.1,
            "response_format" to mapOf("type" to "json_object"),
            "messages" to listOf(
                mapOf("role" to "system", "content" to "$SYSTEM_PROMPT\n\nРЕЛЕВАНТНІ ПРАВИЛА З ЛОКАЛЬНОЇ БАЗИ:\n$relevant"),
                mapOf("role" to "user", "content" to question)
            )
        )

        val conn = (URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $cleanKey")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }

        val body = try {
            conn.outputStream.use { it.write(gson.toJson(payloadMap).toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Groq API: $code $text")
            text
        } finally {
            conn.disconnect()
        }

        val rootJson = JsonParser.parseString(body).asJsonObject
        val raw = rootJson.getAsJsonArray("choices")[0].asJsonObject
            .getAsJsonObject("message")
            .get("content").asString ?: "{}"
        val answer = JsonParser.parseString(raw).asJsonObject
        val mode = answer.get("mode")?.asString ?: "chat"

        if (mode == "case") {
            val sb = StringBuilder()
            var foundViolations = false
            var skippedUnknown = false
            val violations = answer.getAsJsonArray("violations")
            if (violations != null) {
                for (el in violations) {
                    val obj = el.asJsonObject
                    val id = obj.get("id")?.asString?.trim().orEmpty()
                    val blockName = obj.get("block")?.asString?.trim().orEmpty()
                    val why = obj.get("why")?.asString?.trim().orEmpty()
                    val fact = obj.get("fact")?.asString?.trim().orEmpty()

                    val candidates = ruleLookup[id.lowercase()]
                    if (id.isBlank() || candidates.isNullOrEmpty()) {
                        if (id.isNotBlank()) skippedUnknown = true
                        continue
                    }

                    val matched: Pair<RuleBlock, HelperRule>? = when {
                        candidates.size == 1 -> candidates[0]
                        else -> candidates.filter { it.first.name.equals(blockName, ignoreCase = true) }
                            .takeIf { it.size == 1 }?.firstOrNull()
                    }
                    if (matched == null) {
                        skippedUnknown = true
                        continue
                    }

                    foundViolations = true
                    val (b, r) = matched
                    sb.appendLine("• ${r.id} (${b.name}): ${why.ifBlank { "потрібна перевірка контексту" }}")
                    if (fact.isNotBlank()) {
                        if (question.contains(fact, ignoreCase = true)) {
                            sb.appendLine("  Факт із повідомлення: «$fact»")
                        } else {
                            sb.appendLine("  Формулювання ШІ (звір вручну): $fact")
                        }
                    }
                    sb.appendLine("  Стягнення за локальною базою: ${r.p?.takeIf { it.isNotBlank() } ?: "не зазначено"}")
                }
            }
            if (!foundViolations) {
                sb.appendLine("Підтвердженого пункту з локальної бази не визначено. Перевір повний контекст і докази вручну.")
            }
            if (skippedUnknown) {
                sb.appendLine("\nЧастину запропонованих ШІ пунктів пропущено: їх не знайдено в локальній базі.")
            }
            val actions = answer.getAsJsonArray("actions")
            if (actions != null && actions.size() > 0) {
                sb.appendLine("\nЩо робити:")
                actions.forEach { a ->
                    val txt = a.asString.orEmpty()
                    if (txt.isNotBlank()) sb.appendLine("• $txt")
                }
            }
            val note = answer.get("note")?.asString.orEmpty()
            if (note.isNotBlank()) sb.appendLine("\nПримітка: $note")
            return@withContext sb.toString().trim()
        }

        answer.get("reply")?.asString ?: raw
    }

    private fun findRelevantRules(question: String, blocks: List<RuleBlock>): String {
        val tokens = tokenize(question)
            .filter { it.length > 1 && !STOP_WORDS.contains(it.lowercase()) }
            .flatMap { expandToken(it) }
            .distinct()
        if (tokens.isEmpty()) return "Не визначено змістових ключових слів у запиті."

        val scored = blocks.flatMap { block ->
            block.rules.map { rule ->
                val full = "${rule.id} ${rule.t} ${rule.p.orEmpty()} ${rule.n.orEmpty()} ${rule.sec.orEmpty()} ${block.name}".lowercase()
                val score = tokens.sumOf { tok ->
                    when {
                        rule.id.equals(tok, ignoreCase = true) -> 10
                        full.contains(tok.lowercase()) -> 2
                        else -> 0
                    }
                }
                Triple(score, block, rule)
            }
        }.filter { it.first > 0 }
            .sortedByDescending { it.first }
            .take(18)

        if (scored.isEmpty()) return "Збігів у локальній базі не знайдено."
        return scored.joinToString("\n") { (_, b, r) ->
            "[${b.name}] ${r.id}: ${r.t}" +
                (if (!r.p.isNullOrBlank()) " | Стягнення: ${r.p}" else "") +
                (if (!r.n.isNullOrBlank()) " | Прим.: ${r.n}" else "")
        }
    }

    private fun tokenize(text: String): List<String> =
        Regex("[\\p{L}\\p{N}.]+").findAll(text.lowercase()).map { it.value }.toList()

    private fun expandToken(tok: String): List<String> = ALIASES[tok.lowercase()] ?: listOf(tok)

    companion object {
        private const val MODEL = "openai/gpt-oss-120b"
        private val STOP_WORDS = setOf(
            "і", "й", "та", "або", "але", "що", "це", "як", "чи", "де", "коли", "для", "про",
            "на", "у", "в", "до", "із", "з", "за", "по", "від", "мені", "мене", "я", "ми", "ти", "ви",
            "будь", "ласка", "можна", "треба", "робити", "зробити", "поясни", "скажи", "питання", "правило", "правила"
        )
        private val ALIASES = mapOf(
            "дм" to listOf("дм", "dm", "deathmatch"),
            "dm" to listOf("dm", "дм", "deathmatch"),
            "тк" to listOf("тк", "tk", "teamkill"),
            "tk" to listOf("tk", "тк", "teamkill"),
            "дб" to listOf("дб", "db", "driveby", "drive"),
            "db" to listOf("db", "дб", "driveby", "drive"),
            "мас" to listOf("мас", "mass", "масовий"),
            "масдм" to listOf("масдм", "massdm", "mass", "дм", "dm")
        )
        private const val SYSTEM_PROMPT =
            "Ти — помічник адміністрації ігрового проєкту Verba Online. Відповідай природною українською, коротко й доказово.\n" +
            "Терміни: дб/db=Drive By, мас дб=Mass DB (3+), дм/dm=Deathmatch, тк/tk=Team Kill, вч/склад=військова частина, бізвар=війна за бізнес.\n" +
            "Спирайся на передану локальну базу. Не вигадуй номери пунктів чи стягнення.\n" +
            "Формат — лише JSON: {\"mode\":\"chat|case\",\"reply\":\"\",\"block\":\"\",\"violations\":[{\"id\":\"\",\"block\":\"\",\"fact\":\"\",\"why\":\"\"}],\"actions\":[\"\"],\"punishment\":\"\",\"note\":\"\"}"
    }
}
