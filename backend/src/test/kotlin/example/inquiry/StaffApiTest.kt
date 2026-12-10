package example.inquiry

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Clock
import java.time.Instant
import kotlin.test.assertEquals

/** DB を使わない、使う人の置き場の偽物。 */
class InMemoryStaffStore : StaffStore {
    val items = mutableListOf(Staff(1, "花村", true), Staff(2, "森", false))
    private var nextId = 3L

    override fun list(): List<Staff> = items.toList()

    override fun add(name: String): Boolean {
        if (items.size >= 5) return false
        items.add(Staff(nextId++, name, false))
        return true
    }

    override fun rename(id: Long, name: String): Boolean {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return false
        items[i] = items[i].copy(name = name)
        return true
    }

    override fun delete(id: Long): Boolean = items.removeIf { it.id == id && !it.manager }
}

class StaffApiTest {
    private val staff = InMemoryStaffStore()
    private val inquiries = InMemoryInquiryStore()
    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        val clock = Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"), InquiryService.APP_ZONE)
        mockMvc = MockMvcBuilders.standaloneSetup(
            StaffController(staff),
            InquiryController(InquiryService(inquiries, clock, staff)),
        ).setControllerAdvice(ApiErrorHandler()).build()
    }

    private fun json(builder: org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder, body: String) =
        mockMvc.perform(builder.contentType(MediaType.APPLICATION_JSON).content(body))

    private fun names() = staff.items.map { it.name }

    private fun rejected(result: org.springframework.test.web.servlet.ResultActions, message: String) {
        result.andExpect(status().isBadRequest).andExpect(jsonPath("$.message").value(message))
    }

    @Test
    fun `一覧は店長が先頭`() {
        mockMvc.perform(get("/api/staff"))
            .andExpect(jsonPath("$[0].name").value("花村"))
            .andExpect(jsonPath("$[0].manager").value(true))
            .andExpect(jsonPath("$[1].name").value("森"))
    }

    @Test
    fun `追加と改名は、前後の空白を除いて保存する`() {
        json(post("/api/staff"), """{"name":"　海野 "}""").andExpect(status().isOk)
        json(put("/api/staff/2"), """{"name":"林"}""").andExpect(status().isOk)
        assertEquals(listOf("花村", "林", "海野"), names())
        // 同じ名前のままの保存は、断らない
        json(put("/api/staff/2"), """{"name":"林"}""").andExpect(status().isOk)
    }

    @Test
    fun `空・長すぎ・改行・同じ名前は断る`() {
        rejected(json(post("/api/staff"), """{"name":"　 "}"""), "名前を入力してください")
        rejected(json(post("/api/staff"), "{}"), "名前を入力してください")
        rejected(json(post("/api/staff"), """{"name":"${"あ".repeat(41)}"}"""), "名前は 40 文字までです")
        rejected(json(post("/api/staff"), """{"name":"a\nb"}"""), "名前に使えない文字があります")
        rejected(json(post("/api/staff"), """{"name":"森"}"""), "同じ名前があります")
        rejected(json(put("/api/staff/2"), """{"name":"花村"}"""), "同じ名前があります")
        assertEquals(listOf("花村", "森"), names())
    }

    @Test
    fun `5 人まで`() {
        for (name in listOf("a", "b", "c")) json(post("/api/staff"), """{"name":"$name"}""").andExpect(status().isOk)
        rejected(json(post("/api/staff"), """{"name":"d"}"""), "使う人は 5 人までです")
        assertEquals(5, staff.items.size)
    }

    @Test
    fun `店長は消せない。ほかの人は消せる。無い番号は 404`() {
        rejected(mockMvc.perform(delete("/api/staff/1")), "店長は消せません")
        mockMvc.perform(delete("/api/staff/2")).andExpect(status().isOk)
        mockMvc.perform(delete("/api/staff/2")).andExpect(status().isNotFound)
        json(put("/api/staff/99"), """{"name":"x"}""").andExpect(status().isNotFound)
        assertEquals(listOf("花村"), names())
    }

    @Test
    fun `登録に受けた人が残り、改名・削除しても前の記録は変わらない`() {
        json(post("/api/inquiries"), """{"phone":"000-0000-0000","staffId":2,"receivedBy":"偽の名前"}""")
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.receivedBy").value("森"))
        json(put("/api/staff/2"), """{"name":"林"}""").andExpect(status().isOk)
        mockMvc.perform(delete("/api/staff/2")).andExpect(status().isOk)
        assertEquals("森", inquiries.items.single().receivedBy)
    }

    @Test
    fun `消えた人の番号では登録しない。番号が無ければ受けた人は空`() {
        rejected(
            json(post("/api/inquiries"), """{"phone":"000-0000-0000","staffId":99}"""),
            "使う人の名前が見つかりません。左上で選び直してください",
        )
        assertEquals(0, inquiries.items.size)
        json(post("/api/inquiries"), """{"phone":"000-0000-0000"}""").andExpect(status().isCreated)
        assertEquals(null, inquiries.items.single().receivedBy)
    }
}
