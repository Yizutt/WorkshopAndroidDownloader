package top.apricityx.workshop.workshop

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SteamDepotKeySourceTest {
    private val hex = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    private val src = SteamDepotKeySource(okhttp3.OkHttpClient(), providers = emptyList())

    @Test fun `parse lua addappid`() {
        val m = src.parse(SteamDepotKeySource.Kind.Lua, """addappid(3302473, 1, "$hex")""")
        assertThat(m).containsKey(3302473u)
        assertThat(m[3302473u]!!.size).isEqualTo(32)
    }
    @Test fun `parse keyvdf decryption key`() {
        val vdf = "\"457143\"\n{\n\t\"DecryptionKey\"\t\t\"$hex\"\n}"
        val m = src.parse(SteamDepotKeySource.Kind.KeyVdf, vdf)
        assertThat(m).containsKey(457143u)
        assertThat(m[457143u]!!.size).isEqualTo(32)
    }
}
