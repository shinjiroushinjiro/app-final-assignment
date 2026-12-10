package example.inquiry

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDate
import java.time.LocalDateTime

/** 問い合わせの保存先。試験では、DB を使わない偽物に差し替えられるように、入口を分けてある。 */
interface InquiryStore {
    fun add(new: NewInquiry, receivedAt: LocalDateTime): Inquiry

    /** 新しい順に、最大 [limit] 件。 */
    fun listNewestFirst(limit: Int): List<Inquiry>

    fun find(id: Long): Inquiry?

    /**
     * 版の番号が [expectedVersion] の時だけ書き換えて、番号を 1 増やす。書き換えたら true。
     * 相談中と完了は、状態を変えない（切り替えは段階 5 で作る）。
     */
    fun update(id: Long, expectedVersion: Int, change: InquiryChange, status: InquiryStatus): Boolean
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
        jdbc.sql("$SELECT ORDER BY received_at DESC, id DESC LIMIT :limit")
            .param("limit", limit)
            .query { rs, _ -> read(rs) }
            .list()

    override fun find(id: Long): Inquiry? =
        jdbc.sql("$SELECT WHERE id = :id")
            .param("id", id)
            .query { rs, _ -> read(rs) }
            .list()
            .firstOrNull()

    override fun update(id: Long, expectedVersion: Int, change: InquiryChange, status: InquiryStatus): Boolean =
        jdbc.sql(
            "UPDATE inquiries SET customer_name = :name, phone = :phone, request_detail = :detail, " +
                "budget = :budget, pickup_date = :date, pickup_time = :time, " +
                "status = CASE WHEN status IN ('CONSULTING', 'DONE') THEN status ELSE :status END, " +
                "version = version + 1 " +
                "WHERE id = :id AND version = :version",
        )
            .param("name", change.customerName)
            .param("phone", change.phone)
            .param("detail", change.requestDetail)
            .param("budget", change.budget)
            .param("date", change.pickupDate)
            .param("time", change.pickupTime)
            .param("status", status.name)
            .param("id", id)
            .param("version", expectedVersion)
            .update() == 1

    private fun read(rs: ResultSet) = Inquiry(
        id = rs.getLong("id"),
        customerName = rs.getString("customer_name"),
        phone = rs.getString("phone"),
        status = InquiryStatus.valueOf(rs.getString("status")),
        receivedAt = requireNotNull(rs.getObject("received_at", LocalDateTime::class.java)),
        requestDetail = rs.getString("request_detail"),
        budget = rs.getString("budget"),
        pickupDate = rs.getObject("pickup_date", LocalDate::class.java),
        pickupTime = rs.getString("pickup_time"),
        version = rs.getInt("version"),
    )

    private companion object {
        const val SELECT = "SELECT id, customer_name, phone, status, received_at, " +
            "request_detail, budget, pickup_date, pickup_time, version FROM inquiries"
    }
}
