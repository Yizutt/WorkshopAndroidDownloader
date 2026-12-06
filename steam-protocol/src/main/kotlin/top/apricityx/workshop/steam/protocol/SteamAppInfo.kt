package top.apricityx.workshop.steam.protocol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException

sealed class SteamKv {
    abstract val name: String
    data class Section(override val name: String, val children: List<Pair<String, SteamKv>>) : SteamKv() {
        fun child(key: String): SteamKv? = children.firstOrNull { it.first == key }?.second
        fun section(key: String): Section? = child(key) as? Section
        fun str(key: String): String? = (child(key) as? Str)?.value
    }
    data class Str(override val name: String, val value: String) : SteamKv()
    data class Int32(override val name: String, val value: Int) : SteamKv()
    data class U64(override val name: String, val value: Long) : SteamKv()
}

object SteamKeyValues {
    fun parseRoot(bytes: ByteArray): SteamKv.Section? {
        val stream = ByteArrayInputStream(bytes)
        val nodes = readNodes(stream)
        return (nodes.firstOrNull { it.second is SteamKv.Section }?.second) as? SteamKv.Section
    }

    fun parseRootOrWrap(bytes: ByteArray): SteamKv.Section {
        val stream = ByteArrayInputStream(bytes)
        val nodes = readNodes(stream)
        val sec = nodes.firstOrNull { it.second is SteamKv.Section }?.second as? SteamKv.Section
        return sec ?: SteamKv.Section("root", nodes)
    }
    private fun readNodes(stream: ByteArrayInputStream): List<Pair<String, SteamKv>> {
        val out = ArrayList<Pair<String, SteamKv>>()
        while (true) {
            val type = stream.read(); if (type < 0) break; if (type == 0x08) break
            val name = readCString(stream) ?: break
            when (type) {
                0x00 -> out += name to SteamKv.Section(name, readNodes(stream))
                0x01 -> out += name to SteamKv.Str(name, readCString(stream).orEmpty())
                0x02 -> out += name to SteamKv.Int32(name, readInt32(stream))
                0x03, 0x04, 0x06 -> { readInt32(stream); out += name to SteamKv.Int32(name, 0) }
                0x07 -> out += name to SteamKv.U64(name, readInt64(stream))
                0x0A -> { readInt64(stream); out += name to SteamKv.U64(name, 0) }
                else -> return out
            }
        }
        return out
    }
    private fun readCString(stream: ByteArrayInputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) { val x = stream.read(); if (x < 0) return if (b.size() == 0) null else b.toString("UTF-8"); if (x == 0) break; b.write(x) }
        return b.toString("UTF-8")
    }
    private fun readInt32(s: ByteArrayInputStream): Int { var v = 0; for (i in 0 until 4) { val b = s.read(); if (b < 0) throw EOFException(); v = v or (b shl (8 * i)) }; return v }
    private fun readInt64(s: ByteArrayInputStream): Long { var v = 0L; for (i in 0 until 8) { val b = s.read(); if (b < 0) throw EOFException(); v = v or (b.toLong() shl (8 * i)) }; return v }
}


object SteamKeyValuesText {
    fun parseRoot(bytes: ByteArray): SteamKv.Section {
        var text = String(bytes, Charsets.UTF_8)
        if (text.startsWith("\uFEFF")) text = text.substring(1)
        val i = intArrayOf(0)
        val nodes = readDict(text, i)
        val sec = nodes.firstOrNull { it.second is SteamKv.Section }?.second as? SteamKv.Section
        return sec ?: SteamKv.Section("root", nodes)
    }

    private fun readDict(text: String, i: IntArray): List<Pair<String, SteamKv>> {
        val out = ArrayList<Pair<String, SteamKv>>()
        while (true) {
            skipWs(text, i)
            if (i[0] >= text.length) break
            val c = text[i[0]]
            if (c == '}') { i[0]++; break }
            if (c == '[') { skipUntil(text, i, ']'); continue }
            val key = readToken(text, i) ?: break
            skipWs(text, i)
            if (i[0] >= text.length) { out += key to SteamKv.Str(key, ""); break }
            if (text[i[0]] == '{') {
                i[0]++
                out += key to SteamKv.Section(key, readDict(text, i))
            } else {
                out += key to SteamKv.Str(key, readToken(text, i).orEmpty())
            }
        }
        return out
    }

    private fun skipWs(text: String, i: IntArray) {
        while (i[0] < text.length) {
            val c = text[i[0]]
            if (c.isWhitespace()) i[0]++
            else if (c == '/' && i[0] + 1 < text.length && text[i[0] + 1] == '/') {
                while (i[0] < text.length && text[i[0]] != '\n') i[0]++
            } else break
        }
    }

    private fun skipUntil(text: String, i: IntArray, end: Char) {
        while (i[0] < text.length) { val c = text[i[0]++]; if (c == end) return }
    }

    private fun readToken(text: String, i: IntArray): String? {
        if (i[0] >= text.length) return null
        if (text[i[0]] == '"') {
            i[0]++
            val sb = StringBuilder()
            while (i[0] < text.length) {
                val c = text[i[0]++]
                if (c == '\\' && i[0] < text.length) sb.append(text[i[0]++])
                else if (c == '"') break
                else sb.append(c)
            }
            return sb.toString()
        }
        val sb = StringBuilder()
        while (i[0] < text.length) {
            val c = text[i[0]]
            if (c.isWhitespace() || c == '{' || c == '}' || c == '"') break
            sb.append(c); i[0]++
        }
        return if (sb.isEmpty()) null else sb.toString()
    }
}

fun looksLikeTextVdf(bytes: ByteArray): Boolean {
    for (x in bytes) {
        val c = x.toInt() and 0xff
        if (c == 0x20 || c == 0x09 || c == 0x0a || c == 0x0d) continue
        return c == 0x22 || c == 0x7b || c == 0x5b
    }
    return false
}

data class SteamDepotInfo(val depotId: UInt, val sizeBytes: Long, val osList: List<String>, val manifestId: ULong?, val dlcAppId: UInt?, val encrypted: Boolean)
data class SteamAppInfo(val appId: UInt, val buildId: String, val name: String, val type: String, val dlcAppIds: List<UInt>, val depots: List<SteamDepotInfo>)

object SteamAppInfoParser {
    fun parse(appId: UInt, buffer: ByteArray): SteamAppInfo {
        val root = if (looksLikeTextVdf(buffer)) {
            SteamKeyValuesText.parseRoot(buffer)
        } else {
            SteamKeyValues.parseRootOrWrap(buffer)
        }
        val appinfo = root.section("appinfo") ?: root
        val headHex = buffer.take(24).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        val common = appinfo.section("common")
        val extended = appinfo.section("extended")
        val depotsRoot = appinfo.section("depots")
            ?: throw SteamProtocolException(
                "No depots app=$appId head=$headHex size=${buffer.size} topKeys=" +
                    appinfo.children.joinToString(",") { it.first },
            )
        val buildId = depotsRoot?.section("branches")?.section("public")?.str("buildid").orEmpty()
        val dlcIds = extended?.str("listofdlc")?.split(',')?.mapNotNull { it.trim().toUIntOrNull() }.orEmpty()
        val depots = buildList {
            depotsRoot?.children?.forEach { (key, value) ->
                val id = key.toUIntOrNull() ?: return@forEach
                val sec = value as? SteamKv.Section ?: return@forEach
                val size = sec.str("maxsize")?.toLongOrNull() ?: 0L
                val os = sec.section("config")?.str("oslist")?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
                val gid = sec.section("manifests")?.section("public")?.str("gid")?.toULongOrNull()
                val dlc = sec.str("dlcappid")?.toUIntOrNull()
                val enc = sec.str("encrypted") == "1"
                add(SteamDepotInfo(id, size, os, gid, dlc, enc))
            }
        }.sortedBy { it.depotId }
        return SteamAppInfo(appId, buildId, common?.str("name").orEmpty(), common?.str("type").orEmpty(), dlcIds, depots)
    }
}

class SteamAppInfoClient(private val session: SteamCmSession) {
    suspend fun load(appId: UInt): SteamAppInfo {
        val resp = session.requestAppInfo(appId)
        val entry = resp.appsList.firstOrNull { it.appid.toUInt() == appId && it.buffer.size() > 0 }
            ?: throw SteamProtocolException("Steam returned no appinfo for app=$appId")
        return SteamAppInfoParser.parse(appId, entry.buffer.toByteArray())
    }
}
