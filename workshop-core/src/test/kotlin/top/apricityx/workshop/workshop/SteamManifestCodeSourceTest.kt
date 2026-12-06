package top.apricityx.workshop.workshop

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class SteamManifestCodeSourceTest {
    private lateinit var server: MockWebServer
    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.close() }

    private fun resp(body: String, code: Int = 200) = MockResponse.Builder().code(code).body(body).build()

    @Test
    fun `plain number`() = runTest {
        server.enqueue(resp("123456789"))
        val src = SteamManifestCodeSource(OkHttpClient(), providers = listOf(server.url("/{0}").toString()))
        assertThat(src.requestCode(42uL)).isEqualTo(123456789uL)
    }

    @Test
    fun `json content field`() = runTest {
        server.enqueue(resp("""{"content":"5882499896"}"""))
        val src = SteamManifestCodeSource(OkHttpClient(), providers = listOf(server.url("/{0}").toString()))
        assertThat(src.requestCode(42uL)).isEqualTo(5882499896uL)
    }

    @Test
    fun `falls back to next provider`() = runTest {
        server.enqueue(resp("", 500))
        server.enqueue(resp("777"))
        val src = SteamManifestCodeSource(OkHttpClient(), providers = listOf(server.url("/a/{0}").toString(), server.url("/b/{0}").toString()))
        assertThat(src.requestCode(42uL)).isEqualTo(777uL)
    }
}
