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
     */
    fun update(id: Long, expectedVersion: Int, change: InquiryChange, status: InquiryStatus): Boolean

    /** 状態だけを変える（完了・取りやめ・取り消し）。版の番号の扱いは [update] と同じ。 */
    fun changeStatus(id: Long, expectedVersion: Int, status: InquiryStatus, cancelled: Boolean = false): Boolean

    /** 本当に消す。版の番号が合う時だけ。 */
    fun delete(id: Long, expectedVersion: Int): Boolean
}

/**
 * MySQL に保存する。SQL は自分で書き、値は必ず「?」の形（名前つきの入れ物）で渡す。
 * 文字を SQL につなげて作らない（SQL インジェクションを防ぐため）。
 */
@Repository
class JdbcInquiryStore(private val jdbc: JdbcClient) : InquiryStore {
    override fun add(new: NewInquiry, receivedAt: LocalDateTime): Inquiry {
        val keys = GeneratedKeyHolder()
        val status = new.status()
        jdbc.sql(
            "INSERT INTO inquiries (customer_name, phone, status, received_at, received_by, " +
                "consulting, call_requested, call_memo, memo, request_detail, budget, pickup_date, pickup_time, " +
                "receive_way, postal_code, prefecture, city, building, payment_method, paid, card_message, no_card) " +
                "VALUES (:name, :phone, :status, :receivedAt, :receivedBy, :consulting, :call, :callMemo, :memo, " +
                ":detail, :budget, :date, :time, :way, :postal, :prefecture, :city, :building, :method, :paid, " +
                ":card, :noCard)",
        )
            .param("detail", new.requestDetail)
            .param("budget", new.budget)
            .param("date", new.pickupDate)
            .param("time", new.pickupTime)
            .param("way", new.order.receiveWay?.name)
            .param("postal", new.order.postalCode)
            .param("prefecture", new.order.prefecture)
            .param("city", new.order.city)
            .param("building", new.order.building)
            .param("method", new.order.paymentMethod?.name)
            .param("paid", new.order.paid)
            .param("card", new.order.cardMessage)
            .param("noCard", new.order.noCard)
            .param("receivedBy", new.receivedBy)
            .param("name", new.customerName)
            .param("phone", new.phone)
            .param("status", status.name)
            .param("receivedAt", receivedAt)
            .param("consulting", new.followUp.consulting)
            .param("call", new.followUp.callRequested)
            .param("callMemo", new.followUp.callMemo)
            .param("memo", new.memo)
            .update(keys)
        val id = requireNotNull(keys.key) { "保存した番号を受け取れませんでした" }.toLong()
        return Inquiry(
            id, new.customerName, new.phone, status, receivedAt,
            requestDetail = new.requestDetail, budget = new.budget, pickupDate = new.pickupDate,
            pickupTime = new.pickupTime, order = new.order,
            receivedBy = new.receivedBy, followUp = new.followUp, memo = new.memo,
        )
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
                "receive_way = :way, postal_code = :postal, prefecture = :prefecture, city = :city, " +
                "building = :building, payment_method = :method, paid = :paid, card_message = :card, " +
                "no_card = :noCard, consulting = :consulting, call_requested = :call, call_memo = :callMemo, " +
                "memo = :memo, received_at = COALESCE(:receivedAt, received_at), " +
                "status = :status, version = version + 1 " +
                "WHERE id = :id AND version = :version",
        )
            .param("name", change.customerName)
            .param("phone", change.phone)
            .param("detail", change.requestDetail)
            .param("budget", change.budget)
            .param("date", change.pickupDate)
            .param("time", change.pickupTime)
            .param("way", change.order.receiveWay?.name)
            .param("postal", change.order.postalCode)
            .param("prefecture", change.order.prefecture)
            .param("city", change.order.city)
            .param("building", change.order.building)
            .param("method", change.order.paymentMethod?.name)
            .param("paid", change.order.paid)
            .param("card", change.order.cardMessage)
            .param("noCard", change.order.noCard)
            .param("consulting", change.followUp.consulting)
            .param("call", change.followUp.callRequested)
            .param("callMemo", change.followUp.callMemo)
            .param("memo", change.memo)
            .param("receivedAt", change.receivedAt)
            .param("status", status.name)
            .param("id", id)
            .param("version", expectedVersion)
            .update() == 1

    override fun changeStatus(id: Long, expectedVersion: Int, status: InquiryStatus, cancelled: Boolean): Boolean =
        jdbc.sql(
            "UPDATE inquiries SET status = :status, cancelled = :cancelled, version = version + 1 " +
                "WHERE id = :id AND version = :version",
        )
            .param("status", status.name)
            .param("cancelled", cancelled)
            .param("id", id)
            .param("version", expectedVersion)
            .update() == 1

    override fun delete(id: Long, expectedVersion: Int): Boolean =
        jdbc.sql("DELETE FROM inquiries WHERE id = :id AND version = :version")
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
        receivedBy = rs.getString("received_by"),
        memo = rs.getString("memo"),
        cancelled = rs.getBoolean("cancelled"),
        followUp = FollowUp(
            consulting = rs.getBoolean("consulting"),
            callRequested = rs.getBoolean("call_requested"),
            callMemo = rs.getString("call_memo"),
        ),
        order = OrderDetails(
            receiveWay = rs.getString("receive_way")?.let { ReceiveWay.valueOf(it) },
            postalCode = rs.getString("postal_code"),
            prefecture = rs.getString("prefecture"),
            city = rs.getString("city"),
            building = rs.getString("building"),
            paymentMethod = rs.getString("payment_method")?.let { PaymentMethod.valueOf(it) },
            paid = rs.getBoolean("paid"),
            cardMessage = rs.getString("card_message"),
        ),
    )

    private companion object {
        const val SELECT = "SELECT id, customer_name, phone, status, received_at, " +
            "request_detail, budget, pickup_date, pickup_time, version, receive_way, postal_code, prefecture, " +
            "city, building, payment_method, paid, card_message, no_card, received_by, " +
            "consulting, call_requested, call_memo, memo, cancelled FROM inquiries"
    }
}
