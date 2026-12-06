package top.apricityx.workshop.workshop

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 社区 depot 解密密钥源（针对“非拥有者”）。
 * 源：ManifestHub 的 GitHub raw（每 app 的 `<appId>.lua` / `key.vdf`）。
 * 解析：lua `addappid(depot,x,"<64hex>")`；key.vdf `"depot" { ... DecryptionKey "..." "<64hex>" }`。
 */
class SteamDepotKeySource(
    private val client: OkHttpClient,
    private val providers: List<Provider> = DEFAULT_PROVIDERS,
) {
    enum class Kind { Lua, KeyVdf }
    data class Provider(val kind: Kind, val template: String)

    private val cache = ConcurrentHashMap<UInt, Map<UInt, ByteArray>>()

    suspend fun keyFor(appId: UInt, depotId: UInt): ByteArray? = withContext(Dispatchers.IO) {
        cache[appId]?.let { return@withContext it[depotId] }
        val merged = HashMap<UInt, ByteArray>()
        for (p in providers) {
            val url = p.template.replace("{0}", appId.toString())
            val text = runCatching {
                client.newCall(Request.Builder().url(url).header("User-Agent", "WorkshopOnAndroid/1.0").build())
                    .execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
            }.getOrNull()
            if (!text.isNullOrBlank()) merged.putAll(parse(p.kind, text))
            if (merged.containsKey(depotId)) break
        }
        cache[appId] = merged
        merged[depotId]
    }

    fun parse(kind: Kind, text: String): Map<UInt, ByteArray> {
        val out = HashMap<UInt, ByteArray>()
        val regex = when (kind) { Kind.Lua -> LUA_KEY; Kind.KeyVdf -> VDF_KEY }
        for (m in regex.findAll(text)) {
            val id = m.groupValues[1].toUIntOrNull() ?: continue
            hexToBytes(m.groupValues[2])?.let { out[id] = it }
        }
        return out
    }

    private fun hexToBytes(hex: String): ByteArray? {
        if (hex.length != 64) return null
        return runCatching { ByteArray(32) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }.getOrNull()
    }

    companion object {
        private val LUA_KEY = Regex("""addappid\s*\(\s*(\d+)\s*,\s*\d+\s*,\s*"([0-9a-fA-F]{64})"\s*\)""", RegexOption.IGNORE_CASE)
        private val VDF_KEY = Regex("""(?s)"?(\d{2,10})"?\s*\{[^}]*?DecryptionKey"?\s*"?([0-9a-fA-F]{64})"""", RegexOption.IGNORE_CASE)
        private val DEFAULT_PROVIDERS = listOf(
            Provider(Kind.Lua, "https://raw.githubusercontent.com/steamtools-games/ManifestHub3/{0}/{0}.lua"),
            Provider(Kind.KeyVdf, "https://raw.githubusercontent.com/steamtools-games/ManifestHub3/{0}/key.vdf"),
            Provider(Kind.Lua, "https://raw.githubusercontent.com/steamtoolsapp/ManifestHub/{0}/{0}.lua"),
            Provider(Kind.KeyVdf, "https://raw.githubusercontent.com/steamtoolsapp/ManifestHub/{0}/key.vdf"),
        )
    }
}
