package top.apricityx.workshop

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

data class AgentRankedCandidate(val publishedFileId: ULong, val reason: String)
data class AgentRankResult(val picks: List<AgentRankedCandidate>, val recommendation: String = "")

/** Agent：从当前工坊候选里按需求挑出最相关的 2~10 个（复用大模型翻译的凭据）。 */
class WorkshopAgentClient(
    private val credentials: BaiduTranslationCredentials,
    private val client: OkHttpClient = OkHttpClient.Builder().applyDefaultHttpTimeouts().applyAppNetworkLogging("workshop-agent").build(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    suspend fun rank(query: String, candidates: List<Triple<ULong, String, String>>): AgentRankResult = withContext(Dispatchers.IO) {
        val q = query.trim()
        require(q.isNotBlank()) { "请先输入你的需求" }
        if (candidates.isEmpty()) return@withContext AgentRankResult(emptyList(), "当前工坊列表为空，先浏览加载后再筛选。")
        val base = credentials.baseUrl().trimEnd('/')
        val model = credentials.model.trim().ifBlank { "gpt-4o-mini" }
        val listText = candidates.take(60).joinToString("\n") { (id, title, snip) -> "$id\t$title\t${snip.replace('\n',' ').take(80)}" }
        val system = "你是 Steam 工坊助手。根据用户需求，从候选模组中挑选最相关的最多10个。只输出 JSON：{\"picks\":[{\"id\":<number>,\"reason\":\"<简短中文理由>\"}],\"recommendation\":\"<无匹配给一句推荐，否则留空>\"}。id 必须是候选里的数字。"
        val user = "用户需求：$q\n\n候选（id<tab>标题<tab>简介）：\n$listText"
        val body = buildJsonObject {
            put("model", model); put("temperature", 0.2)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role","system"); put("content", system) })
                add(buildJsonObject { put("role","user"); put("content", user) })
            })
        }.toString()
        val req = Request.Builder().url("$base/chat/completions".toHttpUrl())
            .header("Authorization","Bearer ${credentials.apiKey}").header("Content-Type","application/json; charset=utf-8")
            .post(body.toRequestBody(JSON_MEDIA_TYPE)).build()
        client.newCall(req).execute().use { resp ->
            val payload = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Agent 筛选失败：HTTP ${resp.code}")
            val root = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: throw IllegalStateException("Agent 返回无法解析")
            val content = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
            parse(content)
        }
    }

    private fun parse(raw: String): AgentRankResult {
        val text = raw.substringAfter("```json", raw).substringAfter("```", raw).trim().let { if (it.startsWith("{")) it else raw.substringAfter('{', "").let { b -> if (b.isEmpty()) raw else "{$b" } }
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return AgentRankResult(emptyList(), "Agent 未返回可解析结果。")
        val arr = obj["picks"]?.jsonArray
        val picks = (arr?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.contentOrNull?.trim()?.toULongOrNull() ?: return@mapNotNull null
            AgentRankedCandidate(id, o["reason"]?.jsonPrimitive?.contentOrNull.orEmpty().trim())
        } ?: emptyList()).take(30)
        return AgentRankResult(picks, obj["recommendation"]?.jsonPrimitive?.contentOrNull.orEmpty().trim())
    }
    companion object { private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType() }
}
