package top.apricityx.workshop.workshop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 社区 manifest 请求码源：Steam 对“非拥有者”不签发请求码时，
 * 按序尝试社区服务（gmrc.wudrm.com / steam.run …）拿到 manifest 的请求码。
 * 返回纯数字或 JSON（content / requestCode / code 字段）。
 */
class SteamManifestCodeSource(
    private val client: OkHttpClient,
    private val providers: List<String> = DEFAULT_PROVIDERS,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    suspend fun requestCode(manifestId: ULong): ULong = withContext(Dispatchers.IO) {
        for (template in providers) {
            val url = template.replace("{0}", manifestId.toString())
            val text = runCatching {
                client.newCall(Request.Builder().url(url).header("User-Agent", "ManifestDeX/1.0").build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.string()?.trim() else null
                }
            }.getOrNull() ?: continue
            parseCode(text)?.let { return@withContext it }
        }
        0uL
    }

    fun parseCode(text: String?): ULong? {
        if (text.isNullOrBlank()) return null
        text.trim().toULongOrNull()?.takeIf { it > 0uL }?.let { return it }
        if (text.trim().startsWith("{")) {
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
            for (key in RESULT_KEYS) {
                val v = root[key]?.jsonPrimitive?.contentOrNull ?: continue
                v.trim().toULongOrNull()?.takeIf { it > 0uL }?.let { return it }
            }
        }
        return null
    }

    companion object {
        private val RESULT_KEYS = listOf("content", "requestCode", "code")
        private val DEFAULT_PROVIDERS = listOf(
            "https://gmrc.wudrm.com/manifest/{0}",
            "https://manifest.steam.run/api/manifest/{0}",
            "https://manifest.manifestdex.com/{0}",
        )
    }
}
