package example.inquiry

import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

/** パスワードの計算結果（ハッシュ）の置き場。 */
interface PasswordStore {
    /** 未設定なら null。 */
    fun find(): String?

    /** 未設定の時だけ保存する。すでにあれば、何も変えずに false。 */
    fun create(hash: String): Boolean
}

@Repository
class JdbcPasswordStore(private val jdbc: JdbcClient) : PasswordStore {
    override fun find(): String? =
        jdbc.sql("SELECT password_hash FROM login_password WHERE id = 1")
            .query(String::class.java)
            .optional()
            .orElse(null)

    // 番号 1 の行は 1 つしか作れないので、同時に設定しても、後の方は失敗する
    override fun create(hash: String): Boolean =
        try {
            jdbc.sql("INSERT INTO login_password (id, password_hash) VALUES (1, :hash)")
                .param("hash", hash)
                .update() == 1
        } catch (_: DuplicateKeyException) {
            false
        }
}
