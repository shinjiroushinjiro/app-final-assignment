package example.inquiry

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository
import java.time.LocalDateTime

/** 問い合わせの保存先。試験では、DB を使わない偽物に差し替えられるように、入口を分けてある。 */
interface InquiryStore {
    fun add(new: NewInquiry, receivedAt: LocalDateTime): Inquiry

    /** 新しい順に、最大 [limit] 件。 */
    fun listNewestFirst(limit: Int): List<Inquiry>
}

/**
 * MySQL に保存する。SQL は自分で書き、値は必ず「?」の形（名前つきの入れ物）で渡す。
 * 文字を SQL につなげて作らない（SQL インジェクションを防ぐため）。
 */
@Repository
class JdbcInquiryStore(private val jdbc: JdbcClient) : InquiryStore {
    override fun add(new: NewInquiry, receivedAt: LocalDateTime): Inquiry {
        val keys = GeneratedKeyHolder()
        jdbc.sql(
            "INSERT INTO inquiries (customer_name, phone, status, received_at) " +
                "VALUES (:name, :phone, :status, :receivedAt)",
        )
            .param("name", new.customerName)
            .param("phone", new.phone)
            .param("status", InquiryStatus.ON_HOLD.name)
            .param("receivedAt", receivedAt)
            .update(keys)
        val id = requireNotNull(keys.key) { "保存した番号を受け取れませんでした" }.toLong()
        return Inquiry(id, new.customerName, new.phone, InquiryStatus.ON_HOLD, receivedAt)
    }

    override fun listNewestFirst(limit: Int): List<Inquiry> =
        jdbc.sql(
            "SELECT id, customer_name, phone, status, received_at FROM inquiries " +
                "ORDER BY received_at DESC, id DESC LIMIT :limit",
        )
            .param("limit", limit)
            .query { rs, _ ->
                Inquiry(
                    id = rs.getLong("id"),
                    customerName = rs.getString("customer_name"),
                    phone = rs.getString("phone"),
                    status = InquiryStatus.valueOf(rs.getString("status")),
                    receivedAt = requireNotNull(rs.getObject("received_at", LocalDateTime::class.java)),
                )
            }
            .list()
}
