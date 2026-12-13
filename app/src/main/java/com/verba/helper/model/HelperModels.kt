package com.verba.helper.model

import com.google.gson.annotations.SerializedName

data class RuleBlock(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("icon") val icon: String = "📘",
    @SerializedName("rules") val rules: List<HelperRule> = emptyList()
)

data class HelperRule(
    @SerializedName("id") val id: String = "",
    @SerializedName("t") val t: String = "",
    @SerializedName("p") val p: String? = null,
    @SerializedName("n") val n: String? = null,
    @SerializedName("sec") val sec: String? = null
)

data class ReportTemplate(
    @SerializedName("t") val t: String = "Новий шаблон",
    @SerializedName("x") val x: String = ""
)

data class AppSettings(
    val overlayWidthPercent: Float = 0.88f,
    val overlayHeightPercent: Float = 0.72f,
    val overlayOpacity: Float = 0.95f,
    val floatingPillScale: Float = 1.0f,
    val autoUpdateRules: Boolean = true,
    val uiSounds: Boolean = true,
    val liteMode: Boolean = true,
    val autoCollapseOnCopy: Boolean = true,
    val recordingFps: Int = 60,
    val recordingBitrateMbps: Int = 12,
    val recordMicAudio: Boolean = false,
    val groqApiKey: String = "",
    val lastDataCommit: String = "",
    val lastUpdateText: String = "Локальна база"
)

enum class OverlayTab {
    TEMPLATES,
    RULES,
    FRAPS
}

data class AiChatMessage(
    val role: String,
    val content: String
)

data class RecordedClip(
    val name: String,
    val uriString: String,
    val sizeBytes: Long,
    val dateAddedSec: Long
)
