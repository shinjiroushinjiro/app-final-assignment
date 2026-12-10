package example.inquiry

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.core.env.Environment
import org.springframework.dao.DataAccessException
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 本物の MySQL で、保存と一覧（SQL）を確かめる。試験用のデータベース（inquiry_test）だけを使う。
 * 前提: docker compose up -d（DB が無ければ、この試験は失敗する。飛ばさない）。
 * 試験のたびに、試験用データベースの中身（問い合わせ）を空にする。
 */
@Tag("db")
@SpringBootTest(properties = ["MYSQL_DATABASE=${TestDatabase.NAME}"])
class InquiryStoreDbTest {
    @Autowired
    lateinit var context: WebApplicationContext

    @Autowired
    lateinit var guard: LocalOnlyGuardFilter

    @Autowired
    lateinit var store: JdbcInquiryStore

    @Autowired
    lateinit var jdbc: JdbcClient

    @Autowired
    lateinit var environment: Environment

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        // 手元のデータを消さないための守り。接続先が試験用でなければ、ここで止まる
        TestDatabase.requireTestDatabase(environment.getProperty("spring.datasource.url"))
        jdbc.sql("DELETE FROM inquiries").update()
        mockMvc = MockMvcBuilders.webAppContextSetup(context).addFilters<DefaultMockMvcBuilder>(guard).build()
    }

    @Test
    fun `保存した内容が、そのまま読める。日本語・絵文字・SQL を混ぜた名前も、ただの文字として`() {
        val names = listOf(null, "花子", "花😀子", "x'); DROP TABLE inquiries;--", "\\' OR '1'='1")
        val at = LocalDateTime.parse("2026-12-09T21:30:00")
        val saved = names.mapIndexed { i, name -> store.add(NewInquiry(name, "0900000000$i"), at.plusSeconds(i.toLong())) }

        val read = store.listNewestFirst(100)
        assertEquals(names.size, read.size)
        assertEquals(saved.reversed(), read, "新しい順で、保存した値と同じ")
        // 表は無事
        assertEquals(names.size.toLong(), jdbc.sql("SELECT COUNT(*) FROM inquiries").query(Long::class.java).single())
    }

    @Test
    fun `保存した番号は、DB の番号と同じ。状態は保留`() {
        val saved = store.add(NewInquiry(null, "09000000000"), LocalDateTime.parse("2026-12-09T21:30:00"))
        val inDb = jdbc.sql("SELECT id FROM inquiries WHERE phone = '09000000000'").query(Long::class.java).single()
        assertEquals(inDb, saved.id)
        assertEquals(InquiryStatus.ON_HOLD, saved.status)
        assertEquals("ON_HOLD", jdbc.sql("SELECT status FROM inquiries WHERE id = :id").param("id", saved.id).query(String::class.java).single())
    }

    @Test
    fun `日時は、保存しても読んでも、ずれない（時差の変換が入らない）`() {
        val at = LocalDateTime.parse("2026-12-09T21:30:00")
        store.add(NewInquiry(null, "09000000000"), at)
        assertEquals(at, store.listNewestFirst(1).single().receivedAt)
        // DB の中の文字としても、日本時間の値のまま
        val raw = jdbc.sql("SELECT DATE_FORMAT(received_at, '%Y-%m-%d %H:%i:%s') FROM inquiries").query(String::class.java).single()
        assertEquals("2026-12-09 21:30:00", raw)
    }

    @Test
    fun `一覧は、新しい順。同じ時刻なら番号の大きい方が先。件数の上限が効く`() {
        val same = LocalDateTime.parse("2026-12-09T10:00:00")
        val a = store.add(NewInquiry(null, "09000000001"), same)
        val b = store.add(NewInquiry(null, "09000000002"), same)
        val newest = store.add(NewInquiry(null, "09000000003"), same.plusHours(1))
        assertEquals(listOf(newest.id, b.id, a.id), store.listNewestFirst(10).map { it.id })
        assertEquals(listOf(newest.id, b.id), store.listNewestFirst(2).map { it.id })
    }

    @Test
    fun `DB 自身も、不正な値を断る（アプリの入力チェックをすり抜けても）`() {
        val bad = listOf(
            "INSERT INTO inquiries (phone, received_at) VALUES ('', NOW())",
            "INSERT INTO inquiries (phone, received_at) VALUES (REPEAT('1', 21), NOW())",
            "INSERT INTO inquiries (customer_name, phone, received_at) VALUES (REPEAT('あ', 41), '09000000000', NOW())",
            "INSERT INTO inquiries (phone, status, received_at) VALUES ('09000000000', 'HACK', NOW())",
            "INSERT INTO inquiries (phone) VALUES ('09000000000')",
        )
        for (sql in bad) {
            assertFailsWith<DataAccessException>(sql) { jdbc.sql(sql).update() }
        }
        assertEquals(0L, jdbc.sql("SELECT COUNT(*) FROM inquiries").query(Long::class.java).single())
    }

    @Test
    fun `書き足しの欄（用件・予算・受取日・時刻）は、空のままでも登録でき、上限まで入る`() {
        store.add(NewInquiry(null, "09000000000"), LocalDateTime.parse("2026-12-09T21:30:00"))
        val empty = "request_detail IS NULL AND budget IS NULL AND pickup_date IS NULL AND pickup_time IS NULL"
        assertEquals(1L, jdbc.sql("SELECT COUNT(*) FROM inquiries WHERE $empty").query(Long::class.java).single())

        jdbc.sql(
            "UPDATE inquiries SET request_detail = REPEAT('あ', 100), budget = REPEAT('あ', 20), " +
                "pickup_date = '2026-12-24', pickup_time = REPEAT('あ', 20)",
        ).update()
        for (sql in listOf(
            "UPDATE inquiries SET request_detail = REPEAT('あ', 101)",
            "UPDATE inquiries SET budget = REPEAT('あ', 21)",
            "UPDATE inquiries SET pickup_time = REPEAT('あ', 21)",
            "UPDATE inquiries SET pickup_date = '2026-02-30'",
        )) {
            assertFailsWith<DataAccessException>(sql) { jdbc.sql(sql).update() }
        }
    }

    @Test
    fun `書き足しは本物の DB に残る。古い版の番号と無い番号では、何も変わらない`() {
        val saved = store.add(NewInquiry(null, "09000000000"), LocalDateTime.parse("2026-12-09T21:30:00"))
        assertEquals(saved, store.find(saved.id))
        val order = OrderDetails(
            ReceiveWay.DELIVERY, "000-0000", "架空県", "架空市見本町1-1", "見本ビル", PaymentMethod.QR,
            paid = true, cardMessage = "おめでとう😀",
        )
        val change = InquiryChange("花子", "09000000000", "花束😀", "3000円", LocalDate.parse("2026-12-24"), "午前中", order,
            FollowUp(callMemo = "在庫を確かめる\n折り返す😀"), "メモ\n2 行目", LocalDateTime.parse("2026-12-01T09:30"))

        assertTrue(store.update(saved.id, 1, change, change.status()))
        val after = saved.copy(
            customerName = "花子", status = InquiryStatus.ACCEPTED, requestDetail = "花束😀", budget = "3000円",
            pickupDate = LocalDate.parse("2026-12-24"), pickupTime = "午前中", version = 2, order = order,
            followUp = change.followUp, memo = change.memo, receivedAt = requireNotNull(change.receivedAt),
        )
        assertEquals(after, store.find(saved.id))

        val other = change.copy(budget = null)
        assertFalse(store.update(saved.id, 1, other, other.status()))
        assertFalse(store.update(saved.id + 1, 1, other, other.status()))
        assertEquals(listOf(after), store.listNewestFirst(10))
    }

    @Test
    fun `登録の時の相談と電話は、状態と一緒に本物の DB に残る`() {
        val at = LocalDateTime.parse("2026-12-09T21:30:00")
        val consult = store.add(NewInquiry(null, "09000000001", followUp = FollowUp(consulting = true)), at)
        val call = store.add(NewInquiry(null, "09000000002", followUp = FollowUp(true, true, "架空のメモ")), at)
        assertEquals(InquiryStatus.CONSULTING, consult.status)
        assertEquals(InquiryStatus.CONSULTING, call.status)
        assertEquals(consult, store.find(consult.id))
        assertEquals(call, store.find(call.id))
    }

    @Test
    fun `登録の時に全部入れた内容は、本物の DB にそのまま残る`() {
        val order = OrderDetails(
            ReceiveWay.DELIVERY, "000-0000", "架空県", "架空市1", "架空ビル", PaymentMethod.CASH, true, "おめでとう",
        )
        val new = NewInquiry(
            "架空の客", "09000000000", requestDetail = "花束", budget = "3000",
            pickupDate = java.time.LocalDate.parse("2027-01-05"), pickupTime = "午前中", order = order,
        )
        val saved = store.add(new, LocalDateTime.parse("2026-12-09T21:30:00"))
        assertEquals(InquiryStatus.ACCEPTED, saved.status)
        assertEquals(saved, store.find(saved.id))
    }

    @Test
    fun `状態だけの変更は、版の番号が合う時だけ。未払いも保存できる`() {
        val saved = store.add(NewInquiry(null, "09000000000"), LocalDateTime.parse("2026-12-09T21:30:00"))
        assertTrue(store.changeStatus(saved.id, 1, InquiryStatus.UNPAID))
        assertEquals(saved.copy(status = InquiryStatus.UNPAID, version = 2), store.find(saved.id))
        assertFalse(store.changeStatus(saved.id, 1, InquiryStatus.DONE))
        assertFalse(store.changeStatus(saved.id + 1, 1, InquiryStatus.DONE))
        assertEquals(InquiryStatus.UNPAID, store.find(saved.id)?.status)
    }

    @Test
    fun `取りやめの印と削除は、本物の DB でも版の番号が合う時だけ`() {
        val saved = store.add(NewInquiry(null, "09000000000"), LocalDateTime.parse("2026-12-09T21:30:00"))
        assertTrue(store.changeStatus(saved.id, 1, InquiryStatus.DONE, cancelled = true))
        assertEquals(saved.copy(status = InquiryStatus.DONE, cancelled = true, version = 2), store.find(saved.id))
        assertFalse(store.delete(saved.id, 1))
        assertTrue(store.delete(saved.id, 2))
        assertEquals(null, store.find(saved.id))
    }

    @Test
    fun `登録から一覧まで、窓口を通して本物の DB で動く`() {
        val before = LocalDateTime.now(InquiryService.APP_ZONE).minusSeconds(5)
        mockMvc.perform(
            post("/api/inquiries")
                .header("Host", "127.0.0.1:8080")
                .header("Origin", "http://127.0.0.1:5173")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"花子😀","phone":"090-0000-0000"}"""),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.customerName").value("花子😀"))

        mockMvc.perform(get("/api/inquiries").header("Host", "127.0.0.1:8080"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].phone").value("090-0000-0000"))
            .andExpect(jsonPath("$[0].status").value("ON_HOLD"))

        // 受けた日時は、日本時間の「いま」（サーバーの置き場所の時計に左右されない）
        val stored = store.listNewestFirst(1).single().receivedAt
        val after = LocalDateTime.now(ZoneId.of("Asia/Tokyo")).plusSeconds(5)
        assertTrue(stored.isAfter(before) && stored.isBefore(after), "受けた日時が、日本時間の今と合わない: $stored")
    }

    @Test
    fun `外の Origin からの登録は、本物の DB でも保存されない`() {
        mockMvc.perform(
            post("/api/inquiries")
                .header("Host", "127.0.0.1:8080")
                .header("Origin", "http://evil.example")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"phone":"09000000000"}"""),
        ).andExpect(status().isForbidden)
        assertEquals(0L, jdbc.sql("SELECT COUNT(*) FROM inquiries").query(Long::class.java).single())
    }
}
