package example.inquiry

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.boot.runApplication
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.simple.JdbcClient
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * まっさらな DB（本物の MySQL）で、アプリが何も準備せずに起動できるかを確かめる。
 * 第 7 回で見つけた欠陥（まっさらな DB で起動しない）と、履歴の表の分離を、毎回確かめるための試験。
 * 試験用のデータベース（inquiry_test）だけを使う。前提: docker compose up -d
 */
@Tag("db")
class FreshDatabaseStartupDbTest {
    /** 本物の起動と同じ設定で起動する。接続先だけを試験用に替える（コマンドの引数が一番強い）。画面の窓口は開かない。 */
    private fun start(): ConfigurableApplicationContext =
        runApplication<Application>(
            "--MYSQL_DATABASE=${TestDatabase.NAME}",
            "--spring.main.web-application-type=none",
        )

    /** 失敗の理由が、MySQL の「権限がない」（denied）であること。文法の間違いなど、別の理由で通らないように、中の原因を見る。 */
    private fun assertDenied(e: DataAccessException) {
        val cause = e.mostSpecificCause.message.orEmpty()
        assertTrue("denied" in cause, "権限で断られたはず: $cause")
    }

    private fun tablesIn(schema: String): List<String> =
        TestDatabase.admin().use { c ->
            c.prepareStatement("SELECT table_name FROM information_schema.tables WHERE table_schema = ? ORDER BY 1").use { p ->
                p.setString(1, schema)
                p.executeQuery().use { r -> buildList { while (r.next()) add(r.getString(1)) } }
            }
        }

    @Test
    fun `まっさらな DB で、何も準備せずに起動できる。表は本体に、履歴は別のデータベースに入る`() {
        TestDatabase.resetToEmpty()
        assertEquals(emptyList(), tablesIn(TestDatabase.NAME), "試験の前提: まっさらであること")

        start().use { context ->
            TestDatabase.requireTestDatabase(context.environment.getProperty("spring.datasource.url"))
        }

        assertEquals(listOf("inquiries", "login_password", "staff"), tablesIn(TestDatabase.NAME))
        assertEquals(listOf("flyway_schema_history"), tablesIn(TestDatabase.META))
        val applied = TestDatabase.adminQuery("SELECT COUNT(*) FROM `${TestDatabase.META}`.flyway_schema_history WHERE success = 1") { it.getInt(1) }
        assertEquals(11, applied)
    }

    @Test
    fun `使う人は、本物の DB でも 5 人まで。店長は消えない。濁点の違う名前は別の名前`() {
        TestDatabase.resetToEmpty()
        start().use { context ->
            TestDatabase.requireTestDatabase(context.environment.getProperty("spring.datasource.url"))
            val staff = context.getBean(StaffStore::class.java)
            assertEquals(listOf("花村", "森"), staff.list().map { it.name })
            assertTrue(staff.add("はし"))
            assertTrue(staff.add("ばし"))
            assertTrue(staff.add("海野"))
            assertTrue(!staff.add("六人目"))
            val same = staff.list()[1]
            assertTrue(staff.rename(same.id, same.name), "同じ名前のままの保存は、無い扱いにならない")
            val manager = staff.list().first { it.manager }
            assertTrue(!staff.delete(manager.id))
            assertFailsWith<DataAccessException> { staff.rename(staff.list()[1].id, "花村") }
            assertTrue(staff.delete(staff.list()[1].id))
            assertTrue(staff.add("六人目"), "空いた席に足せる")
            assertEquals(5, staff.list().size)

            val inquiries = context.getBean(InquiryStore::class.java)
            val saved = inquiries.add(NewInquiry(null, "000-0000-0000", "海野"), java.time.LocalDateTime.of(2026, 12, 10, 9, 0))
            assertEquals("海野", inquiries.find(saved.id)?.receivedBy)
        }
    }

    @Test
    fun `パスワードの値は、1 件だけ保存でき、後から上書きされない`() {
        TestDatabase.resetToEmpty()
        start().use { context ->
            TestDatabase.requireTestDatabase(context.environment.getProperty("spring.datasource.url"))
            val store = context.getBean(PasswordStore::class.java)
            assertEquals(null, store.find())
            assertTrue(store.create("first-dummy-value"))
            assertTrue(!store.create("second-dummy-value"))
            assertEquals("first-dummy-value", store.find())
        }
    }

    @Test
    fun `2 回目の起動も成功し、履歴は増えない`() {
        TestDatabase.resetToEmpty()
        start().use { }
        start().use { }
        val rows = TestDatabase.adminQuery("SELECT COUNT(*) FROM `${TestDatabase.META}`.flyway_schema_history") { it.getInt(1) }
        assertEquals(11, rows)
    }

    @Test
    fun `アプリ用ユーザーは、データの出し入れだけ。履歴を読めず・消せず、表も作れず・消せない`() {
        TestDatabase.resetToEmpty()
        start().use { context ->
            val jdbc = context.getBean(JdbcClient::class.java)

            // 本来の仕事はできる
            assertEquals(0L, jdbc.sql("SELECT COUNT(*) FROM inquiries").query(Long::class.java).single())

            // できないこと（権限がない）。どれも、DB が断る。
            // 読む操作と書く操作は、実行の方法が違う（SELECT を update で実行すると、権限と関係なく失敗するため、分ける）
            val forbiddenReads = listOf(
                "SELECT COUNT(*) FROM `${TestDatabase.META}`.flyway_schema_history",
                "SELECT COUNT(*) FROM mysql.user",
            )
            for (sql in forbiddenReads) {
                val e = assertFailsWith<DataAccessException>(sql) { jdbc.sql(sql).query { rs, _ -> rs.getLong(1) }.list() }
                assertDenied(e)
            }
            val forbiddenWrites = listOf(
                "DELETE FROM `${TestDatabase.META}`.flyway_schema_history",
                "DROP TABLE `${TestDatabase.META}`.flyway_schema_history",
                "DROP TABLE inquiries",
                "CREATE TABLE should_not_exist (a INT)",
                "ALTER TABLE inquiries ADD COLUMN x INT",
            )
            for (sql in forbiddenWrites) {
                val e = assertFailsWith<DataAccessException>(sql) { jdbc.sql(sql).update() }
                assertDenied(e)
            }
        }
        // 断られた後も、履歴と表は無事
        assertEquals(listOf("inquiries", "login_password", "staff"), tablesIn(TestDatabase.NAME))
        assertTrue(tablesIn(TestDatabase.META).contains("flyway_schema_history"))
    }
}
