package top.apricityx.workshop.steam.protocol

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import org.junit.Test

class SteamAppInfoParserTest {
    @Test
    fun `parses depots dlc buildid`() {
        val info = SteamAppInfoParser.parse(457140u, buf())
        assertThat(info.name).isEqualTo("Oxygen Not Included")
        assertThat(info.buildId).isEqualTo("27104481")
        assertThat(info.dlcAppIds).containsExactly(100u, 200u).inOrder()
        assertThat(info.depots).hasSize(2)
        val d1 = info.depots.first { it.depotId == 3302473u }
        assertThat(d1.sizeBytes).isEqualTo(29511536L)
        assertThat(d1.osList).containsExactly("windows", "linux").inOrder()
        assertThat(d1.manifestId?.toString()).isEqualTo("5882499896305387192")
        assertThat(info.depots.first { it.depotId == 457143u }.dlcAppId).isEqualTo(100u)
    }
    private fun buf(): ByteArray = o {
        sec("appinfo") {
            sec("common") { str("name", "Oxygen Not Included"); str("type", "game") }
            sec("extended") { str("listofdlc", "100,200") }
            sec("depots") {
                sec("branches") { sec("public") { str("buildid", "27104481") } }
                sec("3302473") {
                    str("maxsize", "29511536")
                    sec("config") { str("oslist", "windows,linux") }
                    sec("manifests") { sec("public") { str("gid", "5882499896305387192") } }
                }
                sec("457143") { str("maxsize", "100"); str("dlcappid", "100") }
            }
        }
    }
    private fun o(b: ByteArrayOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().apply(b).toByteArray()
    private fun ByteArrayOutputStream.sec(name: String, b: ByteArrayOutputStream.() -> Unit) { write(0); cs(name); b(); write(8) }
    private fun ByteArrayOutputStream.str(name: String, v: String) { write(1); cs(name); cs(v) }
    private fun ByteArrayOutputStream.cs(v: String) { write(v.toByteArray()); write(0) }
}
