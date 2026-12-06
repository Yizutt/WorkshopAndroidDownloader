package top.apricityx.workshop

import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request

/** 国内稳定性：Steam 域名优先 DoH 解析（doh.pub/阿里/CF），失败回落系统 DNS。 */
class SteamDohDns(
    private val fallback: Dns = Dns.SYSTEM,
    private val endpoints: List<String> = DEFAULT_ENDPOINTS,
    private val timeoutMs: Long = 3500,
) : Dns {
    private data class Entry(val ips: List<InetAddress>, val expiresAt: Long)
    private val cache = ConcurrentHashMap<String, Entry>()
    private val json = Json { ignoreUnknownKeys = true }
    private val dohClient = OkHttpClient.Builder()
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(2 * timeoutMs, TimeUnit.MILLISECONDS)
        .build()

    override fun lookup(hostname: String): List<InetAddress> {
        if (!isSteam(hostname)) return fallback.lookup(hostname)
        val now = System.currentTimeMillis()
        cache[hostname]?.let { if (it.expiresAt > now) return it.ips }
        val ips = query(hostname).ifEmpty { runCatching { fallback.lookup(hostname) }.getOrDefault(emptyList()) }
        if (ips.isNotEmpty()) cache[hostname] = Entry(ips, now + TTL_MS)
        return ips
    }

    private fun query(host: String): List<InetAddress> {
        val acc = LinkedHashSet<String>()
        for (base in endpoints) {
            val join = if (base.contains("?")) "&" else "?"
            runCatching {
                dohClient.newCall(Request.Builder().url("$base${join}name=$host&type=A").header("accept", "application/dns-json").build())
                    .execute().use { r -> if (r.isSuccessful) accumulator(acc, r.body?.string().orEmpty()) }
            }
            if (acc.size >= 4) break
        }
        return acc.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
    }

    private fun accumulator(acc: LinkedHashSet<String>, body: String) {
        val root: JsonObject = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return
        val answers = root["Answer"]?.jsonArray ?: return
        for (e in answers) {
            val o = e as? JsonObject ?: continue
            val type = o["type"]?.jsonPrimitive?.content?.toIntOrNull()
            val data = o["data"]?.jsonPrimitive?.content?.trim().orEmpty()
            if ((type == null || type == 1) && IPV4.matches(data)) acc += data
        }
    }

    private fun isSteam(h: String): Boolean {
        val l = h.lowercase()
        return SUFFIXES.any { l == it || l.endsWith(".$it") }
    }

    companion object {
        private const val TTL_MS = 300_000L
        private val IPV4 = Regex("""^((25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)$""")
        private val DEFAULT_ENDPOINTS = listOf(
            "https://doh.pub/dns-query",
            "https://dns.alidns.com/resolve",
            "https://1.1.1.1/dns-query",
        )
        private val SUFFIXES = listOf(
            "steampowered.com", "steamcommunity.com", "steamcontent.com",
            "steamstatic.com", "steamusercontent.com", "akamaihd.net", "steamserver.com",
        )
    }
}
