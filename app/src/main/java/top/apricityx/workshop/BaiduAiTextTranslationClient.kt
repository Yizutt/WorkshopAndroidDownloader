package top.apricityx.workshop

import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import top.apricityx.workshop.steam.protocol.applyDefaultHttpTimeouts

/** 大模型翻译凭据（OpenAI 兼容）：appId 复用为 Base URL；model 为模型名。 */
data class BaiduTranslationCredentials(
    val appId: String = "",
    val apiKey: String = "",
    val model: String = "gpt-4o-mini",
) {
    fun baseUrl(): String = appId.trim().ifBlank { "https://api.openai.com/v1" }
    fun isConfigured(): Boolean = apiKey.isNotBlank()
}

/** 用大模型 API（OpenAI 兼容 /chat/completions）翻译，保留原类名/签名以便无感替换。 */
class BaiduAiTextTranslationClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .applyDefaultHttpTimeouts()
        .applyAppNetworkLogging("llm-translate")
        .build(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    suspend fun translate(
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
        credentials: BaiduTranslationCredentials,
        reference: String? = null,
    ): String = withContext(Dispatchers.IO) {
        require(credentials.isConfigured()) { "请先在设置中配置大模型翻译的 API Key（以及 Base URL / 模型名）。" }
        val normalizedText = text.trim()
        if (normalizedText.isBlank()) return@withContext normalizedText
        val normalizedReference = reference?.trim()?.takeIf(String::isNotBlank)

        val baseUrl = credentials.baseUrl().trimEnd('/')
        val model = credentials.model.trim().ifBlank { "gpt-4o-mini" }
        val targetName = friendlyTargetName(targetLanguage)
        workshopLogInfo("LLM translation model=$model base=$baseUrl to=$targetLanguage")

        val systemPrompt = "你是专业翻译。把用户提供的文本翻译成${targetName}，只输出译文本身，不要解释、不要加引号或前后缀。"
        val userContent = if (normalizedReference != null) {
            "上下文（仅供参考，不要并入正文）：\n$normalizedReference\n\n----\n$normalizedText"
        } else normalizedText

        val requestJson = buildJsonObject {
            put("model", model)
            put("temperature", 0.2)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                add(buildJsonObject { put("role", "user"); put("content", userContent) })
            })
        }.toString()

        val request = Request.Builder()
            .url("$baseUrl/chat/completions".toHttpUrl())
            .header("Authorization", "Bearer ${credentials.apiKey}")
            .header("Content-Type", "application/json; charset=utf-8")
            .post(requestJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(request).execute().use { response ->
            val payload = response.body?.string().orEmpty()
            val root = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull()
            if (!response.isSuccessful) {
                throw IllegalStateException(root?.let(::extractError)?.let { "大模型翻译失败：$it" } ?: "大模型翻译失败：HTTP ${response.code}。")
            }
            val content = root?.get("choices")?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull?.trim()
            if (!content.isNullOrBlank()) return@withContext content
            throw IllegalStateException(root?.let(::extractError)?.let { "大模型翻译失败：$it" } ?: "大模型翻译返回了无法识别的结果。")
        }
    }

    private fun extractError(root: JsonObject): String? =
        (root["error"]?.takeIf { it is JsonObject }?.jsonObject?.get("message") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
            ?.takeIf(String::isNotBlank) ?: root["message"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private fun friendlyTargetName(code: String): String = when (code.lowercase(Locale.ROOT)) {
            "zh", "zh-cn" -> "简体中文"; "zh-tw" -> "繁體中文"; "en" -> "English"; "jp", "ja" -> "日本語"
            "kor", "ko" -> "한국어"; "de" -> "Deutsch"; "ru" -> "Русский"; "spa", "es" -> "Español"
            "fra", "fr" -> "Français"; "it" -> "Italiano"; "pt" -> "Português"; "ara", "ar" -> "العربية"
            "fi" -> "Suomi"; "sk" -> "Slovenčina"; "swe", "sv" -> "Svenska"; else -> code.ifBlank { "简体中文" }
        }
    }
}

fun mapLocaleLanguageToBaiduLanguage(locale: Locale): String? = when (locale.language.lowercase(Locale.ROOT)) {
    "zh" -> "zh"; "en" -> "en"; "ja" -> "jp"; "ko" -> "kor"; "de" -> "de"; "ru" -> "ru"; "es" -> "spa"
    "fr" -> "fra"; "it" -> "it"; "pt" -> "pt"; "ar" -> "ara"; "fi" -> "fin"; "sk" -> "sk"; "sv" -> "swe"; else -> null
}
