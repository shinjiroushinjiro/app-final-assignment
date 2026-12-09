package example.inquiry

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** DB を使わない、保存先の偽物。試験のたびに空にする。 */
class InMemoryInquiryStore : InquiryStore {
    val items = mutableListOf<Inquiry>()

    /** 入れると、次の操作で、その失敗が起きる（DB が使えない場面の試験用）。 */
    var failure: RuntimeException? = null

    override fun add(new: NewInquiry, receivedAt: LocalDateTime): Inquiry {
        failure?.let { throw it }
        val saved = Inquiry(items.size + 1L, new.customerName, new.phone, InquiryStatus.ON_HOLD, receivedAt)
        items.add(saved)
        return saved
    }

    override fun listNewestFirst(limit: Int): List<Inquiry> {
        failure?.let { throw it }
        return sortedNewestFirst(limit)
    }

    private fun sortedNewestFirst(limit: Int): List<Inquiry> =
        items.sortedWith(compareByDescending<Inquiry> { it.receivedAt }.thenByDescending { it.id }).take(limit)
}

/**
 * 試験用の部品: 偽の保存先と、2026-12-09 21:30（日本時間）で止めた時計。
 * 時計には、わざと小数の秒（.123456）を付ける。DB の日時は秒までなので、返事も秒までになることを確かめるため。
 */
@TestConfiguration
class FakeInquiryConfig {
    @Bean
    @Primary
    fun inMemoryInquiryStore() = InMemoryInquiryStore()

    @Bean
    @Primary
    fun fixedClock(): Clock = Clock.fixed(Instant.parse("2026-12-09T12:30:00.123456Z"), InquiryService.APP_ZONE)
}

/**
 * 登録と一覧の窓口を、アプリ全体を起動した形で確かめる（門番も通す）。
 * 保存先は偽物。本物の DB を使う試験は、別に作る。
 */
@SpringBootTest(
    properties = [
        "spring.flyway.enabled=false",
        "MYSQL_APP_USER=test",
        "MYSQL_APP_PASSWORD=test",
    ],
)
@Import(FakeInquiryConfig::class)
class InquiryApiTest {
    @Autowired
    lateinit var context: WebApplicationContext

    @Autowired
    lateinit var guard: LocalOnlyGuardFilter

    @Autowired
    lateinit var store: InMemoryInquiryStore

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        store.items.clear()
        store.failure = null
        mockMvc = MockMvcBuilders.webAppContextSetup(context).addFilters<DefaultMockMvcBuilder>(guard).build()
    }

    private fun register(
        body: String,
        origin: String? = "http://127.0.0.1:5173",
        host: String = "127.0.0.1:8080",
    ): MockHttpServletRequestBuilder {
        val request = post("/api/inquiries")
            .header("Host", host)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body)
        return if (origin == null) request else request.header("Origin", origin)
    }

    @Test
    fun `電話番号だけで登録できる。状態は保留、日時は日本時間`() {
        mockMvc.perform(register("""{"phone":"090-0000-0000"}"""))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(1))
            .andExpect(jsonPath("$.customerName").value(null as String?))
            .andExpect(jsonPath("$.phone").value("090-0000-0000"))
            .andExpect(jsonPath("$.status").value("ON_HOLD"))
            .andExpect(jsonPath("$.receivedAt").value("2026-12-09T21:30:00"))
        assertEquals(1, store.items.size)
    }

    @Test
    fun `名前つきで登録できる。前後の空白は取る`() {
        mockMvc.perform(register("""{"name":"  花子 ","phone":" 0312345678 "}"""))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.customerName").value("花子"))
            .andExpect(jsonPath("$.phone").value("0312345678"))
    }

    @Test
    fun `利用者は、状態・受けた日時・番号を決められない`() {
        val body = """{"phone":"09000000000","status":"DONE","receivedAt":"2999-01-01T00:00:00","id":999}"""
        mockMvc.perform(register(body))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(1))
            .andExpect(jsonPath("$.status").value("ON_HOLD"))
            .andExpect(jsonPath("$.receivedAt").value("2026-12-09T21:30:00"))
    }

    @Test
    fun `入力が不正なら 400 で、理由を短く返し、保存しない`() {
        val cases = mapOf(
            """{}""" to "電話番号を入力してください",
            """{"phone":"abc"}""" to "電話番号は、数字とハイフンだけで入力してください",
            """{"phone":"090"}""" to "電話番号の数字は、10〜11 けたで入力してください",
            """{"phone":"09000000000","name":"${"あ".repeat(41)}"}""" to "お名前は 40 文字までです",
            """{"phone":null}""" to "電話番号を入力してください",
        )
        for ((body, message) in cases) {
            mockMvc.perform(register(body))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.message").value(message))
        }
        assertTrue(store.items.isEmpty())
    }

    @Test
    fun `壊れた JSON は 400。内部の情報を返さない`() {
        for (body in listOf("{", "これは JSON ではない", """{"phone":["a"]}""", """{"phone":{"x":1}}""", "[]")) {
            val result = mockMvc.perform(register(body))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.message").value("送られた内容を読み取れませんでした"))
                .andReturn()
            val text = result.response.contentAsString
            assertTrue(listOf("Exception", "jackson", "example.inquiry", "line:", "at ").none { it in text }, text)
        }
        assertTrue(store.items.isEmpty())
    }

    @Test
    fun `JSON 以外の送り方は 415 で断る`() {
        mockMvc.perform(
            post("/api/inquiries")
                .header("Host", "127.0.0.1:8080")
                .header("Origin", "http://127.0.0.1:5173")
                .contentType(MediaType.TEXT_PLAIN)
                .content("phone=09000000000"),
        ).andExpect(status().isUnsupportedMediaType)
        assertTrue(store.items.isEmpty())
    }

    @Test
    fun `外のサイトからの登録は、門番が 403 で断り、保存しない`() {
        for (origin in listOf("http://evil.example", "null", "http://127.0.0.1.evil.example:5173", null)) {
            mockMvc.perform(register("""{"phone":"09000000000"}""", origin))
                .andExpect(status().isForbidden)
                .andExpect(content().string(""))
        }
        assertTrue(store.items.isEmpty())
    }

    @Test
    fun `偽の Host からの登録と一覧は、403 で断る`() {
        mockMvc.perform(register("""{"phone":"09000000000"}""", host = "evil.example"))
            .andExpect(status().isForbidden)
        mockMvc.perform(get("/api/inquiries").header("Host", "evil.example"))
            .andExpect(status().isForbidden)
        assertTrue(store.items.isEmpty())
    }

    @Test
    fun `一覧は、新しい順に返す`() {
        store.add(NewInquiry("古い人", "09000000001"), LocalDateTime.parse("2026-12-09T10:00:00"))
        store.add(NewInquiry(null, "09000000002"), LocalDateTime.parse("2026-12-09T20:00:00"))
        mockMvc.perform(get("/api/inquiries").header("Host", "127.0.0.1:8080"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].phone").value("09000000002"))
            .andExpect(jsonPath("$[1].customerName").value("古い人"))
    }

    @Test
    fun `一覧は、1,000 件までに絞る`() {
        repeat(1005) { store.add(NewInquiry(null, "09000000000"), LocalDateTime.parse("2026-12-09T10:00:00").plusSeconds(it.toLong())) }
        mockMvc.perform(get("/api/inquiries").header("Host", "127.0.0.1:8080"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(InquiryService.LIST_LIMIT))
    }

    @Test
    fun `DB が使えない時は 503 で、日本語の短い返事だけ。内部の情報を返さない`() {
        store.failure = org.springframework.dao.DataAccessResourceFailureException(
            "SECRET-SQL: INSERT INTO inquiries ... jdbc:mariadb://127.0.0.1:3306/inquiry",
        )
        val registered = mockMvc.perform(register("""{"phone":"09000000000"}"""))
            .andExpect(status().isServiceUnavailable)
            .andExpect(jsonPath("$.message").value("いま保存できません。しばらくしてから、もう一度お試しください"))
            .andReturn().response.contentAsString
        val listed = mockMvc.perform(get("/api/inquiries").header("Host", "127.0.0.1:8080"))
            .andExpect(status().isServiceUnavailable)
            .andExpect(jsonPath("$.message").value("いま読み込めません。しばらくしてから、もう一度お試しください"))
            .andReturn().response.contentAsString
        for (text in listOf(registered, listed)) {
            assertTrue(listOf("SECRET", "INSERT", "jdbc", "mariadb", "Exception").none { it in text }, text)
        }
    }

    @Test
    fun `登録の窓口は、許した方法だけ（削除などは 405）`() {
        mockMvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/inquiries")
                .header("Host", "127.0.0.1:8080")
                .header("Origin", "http://127.0.0.1:5173"),
        ).andExpect(status().isMethodNotAllowed)
    }
}
