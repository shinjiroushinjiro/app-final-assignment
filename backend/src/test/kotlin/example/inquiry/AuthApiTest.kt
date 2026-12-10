package example.inquiry

import jakarta.servlet.Filter
import jakarta.servlet.http.Cookie
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.core.env.Environment
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** DB を使わない、パスワードの置き場の偽物。 */
class InMemoryPasswordStore : PasswordStore {
    var hash: String? = null

    override fun find(): String? = hash

    override fun create(hash: String): Boolean {
        if (this.hash != null) return false
        this.hash = hash
        return true
    }
}

/** 試験で進められる時計。 */
class MutableClock(var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = InquiryService.APP_ZONE
    override fun withZone(zone: ZoneId): Clock = this
}

@TestConfiguration
class FakeAuthConfig {
    @Bean
    @Primary
    fun passwordStore() = InMemoryPasswordStore()
}

@SpringBootTest(
    properties = [
        "spring.flyway.enabled=false",
        "MYSQL_APP_USER=test",
        "MYSQL_APP_PASSWORD=test",
        "app.login.failure-delay=300ms",
    ],
)
@Import(FakeAuthConfig::class, AuthApiTest.Fakes::class)
class AuthApiTest {
    @TestConfiguration
    class Fakes {
        @Bean
        @Primary
        fun inquiryStore() = InMemoryInquiryStore()

        @Bean
        @Primary
        fun testClock() = MutableClock(Instant.parse("2026-12-10T00:00:00Z"))
    }

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var guard: LocalOnlyGuardFilter
    @Autowired lateinit var passwords: InMemoryPasswordStore
    @Autowired lateinit var clock: MutableClock
    @Autowired lateinit var environment: Environment

    private lateinit var mockMvc: MockMvc
    private val start = Instant.parse("2026-12-10T00:00:00Z")

    @BeforeEach
    fun setUp() {
        passwords.hash = null
        clock.now = start
        val security = context.getBean("springSecurityFilterChain", Filter::class.java)
        mockMvc = MockMvcBuilders.webAppContextSetup(context).addFilters<DefaultMockMvcBuilder>(guard, security).build()
    }

    private fun MockHttpServletRequestBuilder.local() =
        header("Host", "127.0.0.1:8080").header("Origin", "http://127.0.0.1:5173")

    private fun csrf(): Cookie =
        checkNotNull(mockMvc.perform(get("/api/session").local()).andReturn().response.getCookie("XSRF-TOKEN"))

    private fun send(path: String, body: String? = null, session: MockHttpSession = MockHttpSession()): ResultActions {
        val token = csrf()
        val request = post(path).local().session(session).cookie(token).header("X-XSRF-TOKEN", token.value)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(body)
        return mockMvc.perform(request)
    }

    private fun setupBody(password: String, confirm: String = password) =
        """{"password":"$password","confirm":"$confirm"}"""

    private fun loggedIn(): MockHttpSession {
        send("/api/setup", setupBody(PASSWORD)).andExpect(status().isNoContent)
        val session = MockHttpSession()
        send("/api/login", """{"password":"$PASSWORD"}""", session).andExpect(status().isNoContent)
        return session
    }

    private fun list(session: MockHttpSession) = mockMvc.perform(get("/api/inquiries").local().session(session))

    private fun state(session: MockHttpSession, expected: String) {
        mockMvc.perform(get("/api/session").local().session(session))
            .andExpect(jsonPath("$.state").value(expected))
    }

    @Test
    fun `ログインしていないと、読めない`() {
        mockMvc.perform(get("/api/inquiries").local())
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.message").value("ログインしてください"))
    }

    @Test
    fun `ログインしていないと、合言葉があっても書けない`() {
        send("/api/inquiries", """{"phone":"090-0000-0000"}""").andExpect(status().isUnauthorized)
    }

    @Test
    fun `削除と取りやめも、ログインと合言葉が要る`() {
        send("/api/inquiries/1/cancel", """{"version":1}""").andExpect(status().isUnauthorized)
        val token = csrf()
        mockMvc.perform(
            delete("/api/inquiries/1?version=1").local().cookie(token).header("X-XSRF-TOKEN", token.value),
        ).andExpect(status().isUnauthorized)
        mockMvc.perform(delete("/api/inquiries/1?version=1").local().session(loggedIn()))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `合言葉（CSRF）の無い書き込みは断る`() {
        mockMvc.perform(
            post("/api/setup").local().contentType(MediaType.APPLICATION_JSON).content(setupBody(PASSWORD)),
        ).andExpect(status().isForbidden)
        val session = loggedIn()
        mockMvc.perform(
            post("/api/inquiries").local().session(session)
                .contentType(MediaType.APPLICATION_JSON).content("""{"phone":"090-0000-0000"}"""),
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `未設定から、設定して、ログインすると読める。パスワードはそのまま残らない`() {
        state(MockHttpSession(), "SETUP")
        send("/api/setup", setupBody(PASSWORD)).andExpect(status().isNoContent)
        val hash = checkNotNull(passwords.hash)
        assertTrue(hash.startsWith("$2"), "BCrypt の形")
        assertFalse(PASSWORD in hash)

        val session = MockHttpSession()
        state(session, "LOGGED_OUT")
        val before = session.id
        send("/api/login", """{"password":"$PASSWORD"}""", session).andExpect(status().isNoContent)
        assertNotEquals(before, session.id, "番号札は、ログインで変わる")
        state(session, "LOGGED_IN")
        list(session).andExpect(status().isOk)
    }

    @Test
    fun `短い・長すぎる・2 回が合わない時は、保存しない`() {
        val cases = listOf(
            setupBody("a".repeat(11)) to "パスワードは 12 文字以上にしてください",
            setupBody(" ".repeat(12)) to "パスワードは 12 文字以上にしてください",
            setupBody("a".repeat(73)) to "パスワードが長すぎます（半角で 72 文字まで）",
            setupBody(PASSWORD, PASSWORD + "x") to "2 回の入力が合いません",
            "{}" to "パスワードは 12 文字以上にしてください",
            setupBody("ぱすわーどぱすわーど12") to "半角の英数字と記号で入力してください",
            setupBody("ｐａｓｓｗｏｒｄ１２３４") to "半角の英数字と記号で入力してください",
            setupBody("ﾊﾟｽﾜｰﾄﾞpassword") to "半角の英数字と記号で入力してください",
        )
        for ((body, message) in cases) {
            send("/api/setup", body).andExpect(status().isBadRequest).andExpect(jsonPath("$.message").value(message))
        }
        assertNull(passwords.hash)
    }

    @Test
    fun `設定した後は、設定し直せない`() {
        send("/api/setup", setupBody(PASSWORD)).andExpect(status().isNoContent)
        val first = passwords.hash
        send("/api/setup", setupBody("another-password-1")).andExpect(status().isConflict)
        assertEquals(first, passwords.hash)
    }

    @Test
    fun `違うパスワードは、待たせてから断り、ログインしていないままにする`() {
        send("/api/setup", setupBody(PASSWORD)).andExpect(status().isNoContent)
        val session = MockHttpSession()
        for (wrong in listOf("wrong-password-1", "", "a".repeat(100))) {
            val began = System.nanoTime()
            send("/api/login", """{"password":"$wrong"}""", session)
                .andExpect(status().isUnauthorized)
                .andExpect(jsonPath("$.message").value("パスワードが違います"))
            assertTrue(Duration.ofNanos(System.nanoTime() - began) >= Duration.ofMillis(300))
        }
        list(session).andExpect(status().isUnauthorized)
    }

    @Test
    fun `未設定の時は、ログインできない`() {
        send("/api/login", """{"password":"$PASSWORD"}""").andExpect(status().isConflict)
    }

    @Test
    fun `ログアウトすると、読めなくなる`() {
        val session = loggedIn()
        send("/api/logout", session = session).andExpect(status().isNoContent)
        assertTrue(session.isInvalid)
    }

    @Test
    fun `ログインから 12 時間で切れる。使っていても延びない`() {
        val session = loggedIn()
        clock.now = start.plus(Duration.ofHours(12)).minusSeconds(1)
        list(session).andExpect(status().isOk)
        clock.now = start.plus(Duration.ofHours(12))
        list(session).andExpect(status().isUnauthorized)
        assertTrue(session.isInvalid)
    }

    @Test
    fun `番号札の設定`() {
        assertEquals("12h", environment.getProperty("server.servlet.session.timeout"))
        assertEquals("true", environment.getProperty("server.servlet.session.cookie.http-only"))
        assertEquals("strict", environment.getProperty("server.servlet.session.cookie.same-site"))
        assertEquals("12h", environment.getProperty("server.servlet.session.cookie.max-age"))
    }

    private companion object {
        const val PASSWORD = "test-only-password" // 試験だけの値（本物ではない）
    }
}
