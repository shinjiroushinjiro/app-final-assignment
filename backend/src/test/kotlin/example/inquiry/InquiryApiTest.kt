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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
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
        val saved = Inquiry(
            items.size + 1L, new.customerName, new.phone, new.status(), receivedAt,
            requestDetail = new.requestDetail, budget = new.budget, pickupDate = new.pickupDate,
            pickupTime = new.pickupTime, order = new.order,
            receivedBy = new.receivedBy, followUp = new.followUp, memo = new.memo,
        )
        items.add(saved)
        return saved
    }

    override fun listNewestFirst(limit: Int): List<Inquiry> {
        failure?.let { throw it }
        return sortedNewestFirst(limit)
    }

    override fun find(id: Long): Inquiry? {
        failure?.let { throw it }
        return items.find { it.id == id }
    }

    override fun update(id: Long, expectedVersion: Int, change: InquiryChange, status: InquiryStatus): Boolean {
        failure?.let { throw it }
        val i = items.indexOfFirst { it.id == id && it.version == expectedVersion }
        if (i < 0) return false
        items[i] = items[i].copy(
            customerName = change.customerName,
            phone = change.phone,
            status = status,
            requestDetail = change.requestDetail,
            budget = change.budget,
            pickupDate = change.pickupDate,
            pickupTime = change.pickupTime,
            version = expectedVersion + 1,
            order = change.order,
            followUp = change.followUp,
            memo = change.memo,
            receivedAt = change.receivedAt ?: items[i].receivedAt,
        )
        return true
    }

    override fun changeStatus(id: Long, expectedVersion: Int, status: InquiryStatus, cancelled: Boolean): Boolean {
        failure?.let { throw it }
        val i = items.indexOfFirst { it.id == id && it.version == expectedVersion }
        if (i < 0) return false
        items[i] = items[i].copy(status = status, cancelled = cancelled, version = expectedVersion + 1)
        return true
    }

    override fun delete(id: Long, expectedVersion: Int): Boolean {
        failure?.let { throw it }
        return items.removeIf { it.id == id && it.version == expectedVersion }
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
    fun `登録の時に全部入れると、はじめから受付中で、そのまま保存される`() {
        val body = """{"phone":"09000000000","name":"架空の客","requestDetail":"花束","budget":"3000",""" +
            """"pickupDate":"2027-01-05","pickupTime":"午前中","receiveWay":"DELIVERY","prefecture":"架空県",""" +
            """"city":"架空市1","paymentMethod":"CASH","paid":true,"cardMessage":"おめでとう"}"""
        mockMvc.perform(register(body))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.requestDetail").value("花束"))
            .andExpect(jsonPath("$.pickupDate").value("2027-01-05"))
            .andExpect(jsonPath("$.prefecture").value("架空県"))
            .andExpect(jsonPath("$.paid").value(true))
            .andExpect(jsonPath("$.noCard").value(false))
    }

    @Test
    fun `登録でも、書き足しと同じ決まりで断る`() {
        for ((extra, message) in listOf(
            """"pickupDate":"2027-02-30"""" to "受取日が正しくありません",
            """"receiveWay":"POST"""" to "受け取り方が正しくありません",
            """"requestDetail":"${"あ".repeat(101)}"""" to "用件は 100 文字までです",
        )) {
            mockMvc.perform(register("""{"phone":"09000000000",$extra}"""))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.message").value(message))
        }
        assertEquals(0, store.items.size)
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

    private fun change(
        body: String,
        id: String = "1",
        origin: String? = "http://127.0.0.1:5173",
    ): MockHttpServletRequestBuilder {
        val request = put("/api/inquiries/$id")
            .header("Host", "127.0.0.1:8080")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body)
        return if (origin == null) request else request.header("Origin", origin)
    }

    private fun addOne() = store.add(NewInquiry(null, "09000000000"), LocalDateTime.parse("2026-12-09T10:00:00"))

    private val full = mapOf(
        "name" to "花子",
        "phone" to "09000000000",
        "requestDetail" to "誕生日の花束",
        "budget" to "3000円くらい",
        "pickupDate" to "2026-12-24",
        "pickupTime" to "午前中",
        "receiveWay" to "VISIT",
        "paymentMethod" to "CASH",
        "cardMessage" to "おめでとう",
    )

    private val delivery = full + mapOf("receiveWay" to "DELIVERY", "prefecture" to "架空県", "city" to "架空市見本町1-1")

    private fun press(action: String, version: Int?, id: Long = 1, origin: String = "http://127.0.0.1:5173") =
        post("/api/inquiries/$id/$action")
            .header("Host", "127.0.0.1:8080")
            .header("Origin", origin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(if (version == null) "{}" else """{"version":$version}""")

    /** 受付中の記録を 1 件作る（版の番号は 2）。 */
    private fun accepted(paid: Boolean) {
        addOne()
        val sent = if (paid) body(1, full).dropLast(1) + ""","paid":true}""" else body(1, full)
        mockMvc.perform(change(sent)).andExpect(jsonPath("$.status").value("ACCEPTED"))
    }

    @Test
    fun `支払い済みで完了を押すと完了。取り消すと受付中に戻る`() {
        accepted(paid = true)
        mockMvc.perform(press("complete", 2))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("DONE"))
            .andExpect(jsonPath("$.version").value(3))
        mockMvc.perform(press("reopen", 3))
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.version").value(4))
    }

    @Test
    fun `未払いで完了を押すと未払い。支払いを済みにして保存すると受付中に戻る`() {
        accepted(paid = false)
        mockMvc.perform(press("complete", 2)).andExpect(jsonPath("$.status").value("UNPAID"))
        // 支払いが「まだ」のまま書き足しても、未払いのまま
        mockMvc.perform(change(body(3, full))).andExpect(jsonPath("$.status").value("UNPAID"))
        mockMvc.perform(change(body(4, full).dropLast(1) + ""","paid":true}"""))
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
    }

    @Test
    fun `完了の後に支払いを「まだ」にすると未払い。済みのままなら完了のまま`() {
        accepted(paid = true)
        mockMvc.perform(press("complete", 2)).andExpect(jsonPath("$.status").value("DONE"))
        val paid = body(3, full - "budget").dropLast(1) + ""","paid":true}"""
        mockMvc.perform(change(paid)).andExpect(jsonPath("$.status").value("DONE"))
        mockMvc.perform(change(body(4, full))).andExpect(jsonPath("$.status").value("UNPAID"))
        // 取り消すと、中身で決まる（そろっていれば受付中）
        mockMvc.perform(press("reopen", 5)).andExpect(jsonPath("$.status").value("ACCEPTED"))
    }

    @Test
    fun `完了と取り消しは、状態が合わない時・古い版・無い記録・版なしを断り、何も変えない`() {
        val before = addOne() // 保留
        val cases = listOf(
            Triple(press("complete", 1), 400, "この状態では、完了にできません"),
            Triple(press("reopen", 1), 400, "この状態では、取り消せません"),
            Triple(press("complete", 9), 409, "ほかで変更されています。読み直してください"),
            Triple(press("reopen", 9), 409, "ほかで変更されています。読み直してください"),
            Triple(press("complete", 1, id = 99), 404, "この記録は削除されています"),
            Triple(press("complete", null), 400, "送られた内容を読み取れませんでした"),
        )
        for ((request, code, message) in cases) {
            mockMvc.perform(request)
                .andExpect(status().`is`(code))
                .andExpect(jsonPath("$.message").value(message))
        }
        mockMvc.perform(press("complete", 1, origin = "http://evil.example")).andExpect(status().isForbidden)
        assertEquals(before, store.items.single())
    }

    @Test
    fun `配達は、都道府県と市区町村がそろうと受付中。郵便番号と建物名は無くてもよい`() {
        addOne()
        mockMvc.perform(change(body(1, delivery)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.receiveWay").value("DELIVERY"))
            .andExpect(jsonPath("$.city").value("架空市見本町1-1"))
            .andExpect(jsonPath("$.paid").value(false))
        mockMvc.perform(change(body(2, delivery - "prefecture"))).andExpect(jsonPath("$.status").value("ON_HOLD"))
        mockMvc.perform(change(body(3, delivery - "city"))).andExpect(jsonPath("$.status").value("ON_HOLD"))
    }

    @Test
    fun `来店に変えると、届け先は残さない。カードなしでも受付中になれる`() {
        addOne()
        mockMvc.perform(change(body(1, delivery + ("postalCode" to "000-0000"))))
            .andExpect(jsonPath("$.postalCode").value("000-0000"))
        val visit = body(2, delivery - "cardMessage" + ("receiveWay" to "VISIT")).dropLast(1) + ""","noCard":true,"paid":true}"""
        mockMvc.perform(change(visit))
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.noCard").value(true))
            .andExpect(jsonPath("$.paid").value(true))
            .andExpect(jsonPath("$.prefecture").value(null as String?))
            .andExpect(jsonPath("$.city").value(null as String?))
            .andExpect(jsonPath("$.postalCode").value(null as String?))
    }

    @Test
    fun `注文の中身の入力が不正なら 400 で、何も変えない`() {
        val before = addOne()
        val cases = listOf(
            body(1, full + ("receiveWay" to "POST")) to "受け取り方が正しくありません",
            body(1, full + ("paymentMethod" to "CARD")) to "支払い方法が正しくありません",
            body(1, full + ("cardMessage" to "あ".repeat(101))) to "メッセージカードは 100 文字までです",
            body(1, full).dropLast(1) + ""","noCard":true}""" to "メッセージカードか「カードなし」の、どちらかにしてください",
            body(1, delivery + ("postalCode" to "12345")) to "郵便番号は、7 けたの数字で入力してください",
            body(1, delivery + ("prefecture" to "あ".repeat(11))) to "都道府県は 10 文字までです",
            body(1, delivery + ("city" to "あ".repeat(101))) to "市区町村と番地は 100 文字までです",
            body(1, delivery + ("building" to "あ".repeat(101))) to "建物名は 100 文字までです",
        )
        for ((sent, message) in cases) {
            mockMvc.perform(change(sent))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.message").value(message))
        }
        assertEquals(before, store.items.single())
    }

    private fun body(version: Int, fields: Map<String, String>) =
        (listOf("\"version\":$version") + fields.map { (k, v) -> "\"$k\":\"$v\"" }).joinToString(",", "{", "}")

    @Test
    fun `全部そろうと受付中になり、版の番号が増える`() {
        addOne()
        mockMvc.perform(change(body(1, full)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.pickupDate").value("2026-12-24"))
            .andExpect(jsonPath("$.version").value(2))
            .andExpect(jsonPath("$.receivedAt").value("2026-12-09T10:00:00"))
    }

    @Test
    fun `どれか 1 つでも欠けると保留。受付中の欄を消せば、保留に戻る`() {
        addOne()
        var version = 1
        for (missing in listOf("name", "requestDetail", "budget", "pickupDate", "pickupTime", "receiveWay", "paymentMethod")) {
            mockMvc.perform(change(body(version++, full)))
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
            mockMvc.perform(change(body(version++, full - missing)))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.status").value("ON_HOLD"))
        }
        // メッセージカードは、空なら「カードなし」なので、受付中のまま
        mockMvc.perform(change(body(version++, full - "cardMessage")))
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.noCard").value(true))
        // 空白だけは、空と同じ
        mockMvc.perform(change(body(version, full + ("budget" to " 　 "))))
            .andExpect(jsonPath("$.status").value("ON_HOLD"))
            .andExpect(jsonPath("$.budget").value(null as String?))
    }

    @Test
    fun `相談は電話の約束があっても相談中、電話するだけなら保留。戻すと中身で決まり、電話のメモは残る`() {
        addOne()
        fun send(version: Int, extra: String) =
            mockMvc.perform(change(body(version, full).dropLast(1) + ",$extra}")).andExpect(status().isOk)

        send(1, """"consulting":true""")
            .andExpect(jsonPath("$.status").value("CONSULTING"))
            .andExpect(jsonPath("$.consulting").value(true))
        send(2, """"consulting":true,"callRequested":true,"callMemo":" 在庫を確かめる\r\n折り返す """")
            .andExpect(jsonPath("$.status").value("CONSULTING"))
            .andExpect(jsonPath("$.callMemo").value("在庫を確かめる\n折り返す"))
        send(3, """"callRequested":true""")
            .andExpect(jsonPath("$.status").value("ON_HOLD"))
        send(4, """"callRequested":false,"callMemo":"在庫を確かめる"""")
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.callMemo").value("在庫を確かめる"))
    }

    @Test
    fun `電話のメモは 500 文字まで。改行のほかの制御文字は断る`() {
        addOne()
        for ((memo, message) in listOf(
            "あ".repeat(501) to "電話のメモは 500 文字までです",
            "a\\tb" to "電話のメモに使えない文字があります",
        )) {
            mockMvc.perform(change(body(1, full + ("callMemo" to memo))))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.message").value(message))
        }
    }

    @Test
    fun `メモは保存でき、送らなければ消える。状態は変えない`() {
        addOne()
        mockMvc.perform(change(body(1, full + ("memo" to " 青い花は避ける\\n夕方に連絡 "))))
            .andExpect(jsonPath("$.memo").value("青い花は避ける\n夕方に連絡"))
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
        mockMvc.perform(change(body(2, full))).andExpect(jsonPath("$.memo").value(null as String?))
        mockMvc.perform(change(body(3, full + ("memo" to "あ".repeat(501)))))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("メモは 500 文字までです"))
    }

    @Test
    fun `受けた日時は直せる。送らなければそのまま。先の日時と形の違う値は断る`() {
        addOne()
        mockMvc.perform(change(body(1, full + ("receivedAt" to "2026-12-01T09:30"))))
            .andExpect(jsonPath("$.receivedAt").value("2026-12-01T09:30:00"))
        mockMvc.perform(change(body(2, full))).andExpect(jsonPath("$.receivedAt").value("2026-12-01T09:30:00"))
        for ((value, message) in listOf(
            "2999-01-01T00:00" to "受けた日時に、先の日時は入れられません",
            "2026-02-30T10:00" to "受けた日時が正しくありません",
            "2026-12-01" to "受けた日時が正しくありません",
            "" to "受けた日時が正しくありません",
        )) {
            mockMvc.perform(change(body(3, full + ("receivedAt" to value))))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.message").value(message))
        }
        assertEquals(LocalDateTime.parse("2026-12-01T09:30"), store.items.single().receivedAt)
    }

    @Test
    fun `取りやめは印を付けて完了にする。直しても完了のまま。取り消すと中身で戻り、完了と未払いは取りやめられない`() {
        addOne()
        mockMvc.perform(press("cancel", 1))
            .andExpect(jsonPath("$.status").value("DONE"))
            .andExpect(jsonPath("$.cancelled").value(true))
        mockMvc.perform(press("cancel", 2)).andExpect(status().isBadRequest)
        mockMvc.perform(change(body(2, full)))
            .andExpect(jsonPath("$.status").value("DONE"))
            .andExpect(jsonPath("$.cancelled").value(true))
        mockMvc.perform(press("reopen", 3))
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.cancelled").value(false))
        mockMvc.perform(press("complete", 4)).andExpect(jsonPath("$.status").value("UNPAID"))
        mockMvc.perform(press("cancel", 5))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("この状態では、取りやめにできません"))
    }

    @Test
    fun `削除は版の番号が合う時だけ。古い版・番号なし・無い記録では何も消えない`() {
        addOne()
        fun remove(path: String, origin: String = "http://127.0.0.1:5173") =
            delete(path).header("Host", "127.0.0.1:8080").header("Origin", origin)
        mockMvc.perform(remove("/api/inquiries/1")).andExpect(status().isBadRequest)
        mockMvc.perform(remove("/api/inquiries/1?version=9")).andExpect(status().isConflict)
        mockMvc.perform(remove("/api/inquiries/2?version=1")).andExpect(status().isNotFound)
        mockMvc.perform(remove("/api/inquiries/1?version=1", "http://evil.example")).andExpect(status().isForbidden)
        assertEquals(1, store.items.size)
        mockMvc.perform(remove("/api/inquiries/1?version=1")).andExpect(status().isNoContent)
        assertTrue(store.items.isEmpty())
        mockMvc.perform(remove("/api/inquiries/1?version=1")).andExpect(status().isNotFound)
    }

    @Test
    fun `古い版の番号での保存は 409 で断り、先の内容を残す`() {
        addOne()
        mockMvc.perform(change(body(1, full))).andExpect(status().isOk)
        mockMvc.perform(change(body(1, full - "budget")))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.message").value("ほかで変更されています。読み直してください"))
        assertEquals("3000円くらい", store.items.single().budget)
        assertEquals(2, store.items.single().version)
    }

    @Test
    fun `無い記録への保存は 404 で、新しく作らない`() {
        mockMvc.perform(change(body(1, full), id = "99"))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value("この記録は削除されています"))
        assertTrue(store.items.isEmpty())
    }

    @Test
    fun `書き足しの入力が不正なら 400 で、何も変えない`() {
        val before = addOne()
        val cases = listOf(
            body(1, full - "phone") to "電話番号を入力してください",
            body(1, full + ("name" to "あ".repeat(41))) to "お名前は 40 文字までです",
            body(1, full + ("requestDetail" to "あ".repeat(101))) to "用件は 100 文字までです",
            body(1, full + ("budget" to "あ".repeat(21))) to "予算は 20 文字までです",
            body(1, full + ("pickupTime" to "あ".repeat(21))) to "受取の時刻は 20 文字までです",
            body(1, full + ("requestDetail" to "a\\nb")) to "用件に使えない文字があります",
            body(1, full + ("pickupDate" to "2026-02-30")) to "受取日が正しくありません",
            body(1, full + ("pickupDate" to "+12026-01-01")) to "受取日が正しくありません",
            body(1, full + ("pickupDate" to "0001-01-01")) to "受取日が正しくありません",
            """{"phone":"09000000000"}""" to "送られた内容を読み取れませんでした",
            "{" to "送られた内容を読み取れませんでした",
        )
        for ((sent, message) in cases) {
            mockMvc.perform(change(sent))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.message").value(message))
        }
        mockMvc.perform(change(body(1, full), id = "abc"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("送られた内容を読み取れませんでした"))
        assertEquals(before, store.items.single())
    }

    @Test
    fun `外のサイトからの書き足しは 403 で、何も変えない`() {
        val before = addOne()
        for (origin in listOf("http://evil.example", "null", null)) {
            mockMvc.perform(change(body(1, full), origin = origin)).andExpect(status().isForbidden)
        }
        assertEquals(before, store.items.single())
    }

    @Test
    fun `書き足しの時に DB が使えなければ 503 で、保存の文を返す`() {
        store.failure = org.springframework.dao.DataAccessResourceFailureException("SECRET")
        mockMvc.perform(change(body(1, full)))
            .andExpect(status().isServiceUnavailable)
            .andExpect(jsonPath("$.message").value("いま保存できません。しばらくしてから、もう一度お試しください"))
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
