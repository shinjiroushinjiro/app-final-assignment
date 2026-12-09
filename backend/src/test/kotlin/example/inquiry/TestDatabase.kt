package example.inquiry

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

/**
 * DB を使う試験の道具。
 *
 * 守り: 試験は、試験用のデータベース（inquiry_test と inquiry_test_meta）にしか触らない。
 * 手元のデータが入っている inquiry には、触らない（名前が違う）。
 * 試験用のデータベースは、db/init の手順が、最初の起動の時に作る。
 */
object TestDatabase {
    const val NAME = "inquiry_test"
    const val META = "inquiry_test_meta"

    // 接続先（ポート 3306 は、docker-compose.yml で 127.0.0.1 だけに開けてある）
    private const val ADMIN_URL = "jdbc:mariadb://127.0.0.1:3306/?sslMode=trust"

    private val dotEnv: Map<String, String> by lazy {
        // 試験は backend/ で動くので、リポジトリ直下の .env は 1 つ上。無ければ空（CI は環境変数で渡す）
        val file = Path.of("..", ".env")
        if (!Files.exists(file)) {
            emptyMap()
        } else {
            Files.readAllLines(file)
                .filter { '=' in it && !it.trimStart().startsWith("#") }
                .associate { it.substringBefore('=').trim() to it.substringAfter('=') }
        }
    }

    private fun setting(key: String): String =
        System.getenv(key) ?: dotEnv[key]
            ?: error("$key がありません。.env を作るか、環境変数で渡してください（docker compose up -d の後に実行）")

    /** 表を作る人（試験用データベースの全権限）で、サーバーにつなぐ。値は表示しない。 */
    fun admin(): Connection = DriverManager.getConnection(ADMIN_URL, setting("MYSQL_USER"), setting("MYSQL_PASSWORD"))

    /** 試験用のデータベースを、まっさらにする（消して、空で作り直す）。手元のデータの inquiry には触らない。 */
    fun resetToEmpty() {
        admin().use { connection ->
            connection.createStatement().use { statement ->
                for (sql in listOf(
                    "DROP DATABASE IF EXISTS `$META`",
                    "DROP DATABASE IF EXISTS `$NAME`",
                    "CREATE DATABASE `$NAME` CHARACTER SET utf8mb4",
                    "CREATE DATABASE `$META` CHARACTER SET utf8mb4",
                )) {
                    statement.execute(sql)
                }
            }
        }
    }

    /** 1 つの値を返す問い合わせ（確認用）。表を作る人の目で読む。 */
    fun <T> adminQuery(sql: String, read: (java.sql.ResultSet) -> T): T =
        admin().use { c -> c.createStatement().use { s -> s.executeQuery(sql).use { r -> r.next(); read(r) } } }

    /** つなぎ先が、試験用データベースであることを確かめる。違えば、何もせずに止める（手元のデータを守る）。 */
    fun requireTestDatabase(jdbcUrl: String?) {
        check(jdbcUrl != null && jdbcUrl.contains("/$NAME?")) {
            "試験の接続先が、試験用のデータベース（$NAME）ではありません。手元のデータを守るため、止めます。"
        }
    }
}
