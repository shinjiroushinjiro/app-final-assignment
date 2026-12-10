package example.inquiry

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.core.env.Environment
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import kotlin.test.assertEquals

/**
 * アプリ全体を起動した形で、門番と設定が効いているかを確かめる。
 * 門番は DB を使わないので、この試験では DB への接続と Flyway を切る
 * （CI には DB も .env も無いため。DB の確認は別の試験で行う）。
 */
@SpringBootTest(
    properties = [
        "spring.flyway.enabled=false",
        "MYSQL_APP_USER=test",
        "MYSQL_APP_PASSWORD=test",
    ],
)
@org.springframework.context.annotation.Import(FakeAuthConfig::class)
class LocalOnlyGuardTest {
    @Autowired
    lateinit var context: WebApplicationContext

    @Autowired
    lateinit var guard: LocalOnlyGuardFilter

    @Autowired
    lateinit var environment: Environment

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        // 実際に登録されている門番の部品を使う。部品が無くなれば、ここで失敗する。
        mockMvc = MockMvcBuilders.webAppContextSetup(context).addFilters<org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder>(guard).build()
    }

    private fun MockHttpServletRequestBuilder.host(value: String?) =
        if (value == null) this else header("Host", value)

    @Test
    fun `待ち受ける宛先は 127_0_0_1 だけ`() {
        assertEquals("127.0.0.1", environment.getProperty("server.address"))
    }

    @Test
    fun `本物の Host は通る`() {
        for (host in listOf("127.0.0.1:8080", "localhost:8080", "LOCALHOST:8080", "127.0.0.1")) {
            mockMvc.perform(get("/api/session").host(host))
                .andExpect(status().isOk)
        }
    }

    @Test
    fun `偽の Host は 403 で断り、理由を返さない`() {
        val fakes = listOf(
            "evil.example", "evil.example:8080", "127.0.0.1.evil.example",
            "localhost.evil.example:8080", "[::1]:8080", "192.168.0.10:8080", "",
        )
        for (host in fakes) {
            mockMvc.perform(get("/api/session").host(host))
                .andExpect(status().isForbidden)
                .andExpect(content().string(""))
        }
    }

    @Test
    fun `Host が無い呼び出しも断る`() {
        mockMvc.perform(get("/api/session"))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `読み取りは Origin を見ない`() {
        mockMvc.perform(get("/api/session").host("127.0.0.1:8080").header("Origin", "http://evil.example"))
            .andExpect(status().isOk)
    }

    @Test
    fun `書き込みは、偽の Origin と Origin 無しを断る`() {
        for (origin in listOf("http://evil.example", "http://127.0.0.1.evil.example:5173", "null", "http://localhost:9999")) {
            mockMvc.perform(post("/api/session").host("127.0.0.1:8080").header("Origin", origin))
                .andExpect(status().isForbidden)
        }
        mockMvc.perform(post("/api/session").host("127.0.0.1:8080"))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `書き込みは、許した画面の Origin なら門番を通る`() {
        // 窓口は GET だけなので、門番を通ると 405（許していない方法）になる。403 でないことが目的。
        for (origin in listOf("http://localhost:5173", "http://127.0.0.1:5173")) {
            mockMvc.perform(post("/api/session").host("127.0.0.1:8080").header("Origin", origin))
                .andExpect(status().isMethodNotAllowed)
        }
    }

    @Test
    fun `門番を付けない作りだと、偽の Host が通る（この試験が門番に頼っている証拠）`() {
        val withoutGuard = MockMvcBuilders.webAppContextSetup(context).build()
        withoutGuard.perform(get("/api/session").host("evil.example"))
            .andExpect(status().isOk)
        assertThrows<AssertionError> {
            withoutGuard.perform(get("/api/session").host("evil.example"))
                .andExpect(status().isForbidden)
        }
    }
}
