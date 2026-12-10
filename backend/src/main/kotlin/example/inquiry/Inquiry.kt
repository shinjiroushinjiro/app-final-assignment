package example.inquiry

import com.fasterxml.jackson.annotation.JsonUnwrapped
import java.time.LocalDate
import java.time.LocalDateTime

/** 問い合わせの状態。DB の status の値と同じ名前（V5 の CHECK と合わせる）。画面の文字（保留など）は画面側で付ける。 */
enum class InquiryStatus { ON_HOLD, CONSULTING, ACCEPTED, UNPAID, DONE }

/** 受け取り方（来店・配達）。DB の値と同じ名前。画面の文字は画面側で付ける。 */
enum class ReceiveWay { VISIT, DELIVERY }

/** 支払い方法（現金・QRコード決済・振込）。 */
enum class PaymentMethod { CASH, QR, TRANSFER }

/** 注文の中身のうち、段階 3 で足した欄。配達先は、配達の時だけ持つ。 */
data class OrderDetails(
    val receiveWay: ReceiveWay? = null,
    val postalCode: String? = null,
    val prefecture: String? = null,
    val city: String? = null,
    val building: String? = null,
    val paymentMethod: PaymentMethod? = null,
    val paid: Boolean = false,
    val cardMessage: String? = null,
    /** 文面が無ければ「カードなし」（最初から選ばれている）。 */
    val noCard: Boolean = cardMessage == null,
) {
    /** 受付中に必要な欄がそろっているか。支払いが「まだ」でもよい。郵便番号と建物名は無くてもよい。 */
    fun complete(): Boolean =
        receiveWay != null && paymentMethod != null &&
            (receiveWay != ReceiveWay.DELIVERY || (prefecture != null && city != null))
}

/** 相談と、こちらから電話する（段階 5-1）。 */
data class FollowUp(
    val consulting: Boolean = false,
    val callRequested: Boolean = false,
    /** 「電話しない」に戻しても残す。 */
    val callMemo: String? = null,
) {
    /**
     * この中身で決まる状態。相談なら相談中（折り返し電話の約束があっても）、電話するだけなら保留。
     * どちらでもなければ null。
     */
    fun status(): InquiryStatus? = when {
        consulting -> InquiryStatus.CONSULTING
        callRequested -> InquiryStatus.ON_HOLD
        else -> null
    }
}

/** 保存してある問い合わせ。 */
data class Inquiry(
    val id: Long,
    val customerName: String?,
    val phone: String,
    val status: InquiryStatus,
    val receivedAt: LocalDateTime,
    val requestDetail: String? = null,
    val budget: String? = null,
    val pickupDate: LocalDate? = null,
    val pickupTime: String? = null,
    /** 何回目の内容か。書き足す時に、画面が持っている番号を送り返す。 */
    val version: Int = 1,
    /** 返事では、この中の欄を、ほかの欄と同じ段に並べる。 */
    @get:JsonUnwrapped
    val order: OrderDetails = OrderDetails(),
    /** 受けた人（受けた時の名前の文字）。書き足しても変わらない。 */
    val receivedBy: String? = null,
    @get:JsonUnwrapped
    val followUp: FollowUp = FollowUp(),
    val memo: String? = null,
    /** 取りやめて完了にした。 */
    val cancelled: Boolean = false,
) {
    /** 今の中身（完了を取り消す時に、どの状態に戻すかを決める）。 */
    fun asChange() =
        InquiryChange(customerName, phone, requestDetail, budget, pickupDate, pickupTime, order, followUp, memo)
}

/** 完了・取り消しの依頼。画面が持っている版の番号だけを受け取る。 */
class VersionRequest {
    var version: Int? = null
}

/** 書き足しで保存する内容（入力チェックを通った後のもの）。空の欄は null。 */
data class InquiryChange(
    val customerName: String?,
    val phone: String,
    val requestDetail: String?,
    val budget: String?,
    val pickupDate: LocalDate?,
    val pickupTime: String?,
    val order: OrderDetails = OrderDetails(),
    val followUp: FollowUp = FollowUp(),
    val memo: String? = null,
    /** 直した受けた日時。直さない時は null。 */
    val receivedAt: LocalDateTime? = null,
) {
    /** 要件定義書 7・12 章: 電話・相談が無く、メモ以外が全部そろえば受付中、抜けがあれば保留。 */
    fun status(): InquiryStatus = followUp.status() ?: if (
        listOf(customerName, requestDetail, budget, pickupDate, pickupTime).all { it != null } && order.complete()
    ) {
        InquiryStatus.ACCEPTED
    } else {
        InquiryStatus.ON_HOLD
    }

    /**
     * 書き足した後の状態（要件定義書 6 章）。
     * - 渡した後（完了・未払い）に支払いが「まだ」なら、未払い。未払いを済みにしたら、中身で受付中か保留に戻る
     */
    fun statusAfterSave(current: InquiryStatus): InquiryStatus = when {
        current == InquiryStatus.DONE && order.paid -> current
        (current == InquiryStatus.DONE || current == InquiryStatus.UNPAID) && !order.paid -> InquiryStatus.UNPAID
        else -> status()
    }
}

/** 登録と書き足しで、画面から届く欄。状態は読まない（利用者が決められない）。 */
open class InquiryFields {
    var name: String? = null
    var phone: String? = null
    var requestDetail: String? = null
    var budget: String? = null
    var pickupDate: String? = null
    var pickupTime: String? = null
    var receiveWay: String? = null
    var postalCode: String? = null
    var prefecture: String? = null
    var city: String? = null
    var building: String? = null
    var paymentMethod: String? = null
    var paid: Boolean? = null
    var cardMessage: String? = null
    var noCard: Boolean? = null
    var consulting: Boolean? = null
    var callRequested: Boolean? = null
    var callMemo: String? = null
    var memo: String? = null
}

/** 画面から届く、書き足しの依頼。 */
class InquiryUpdateRequest : InquiryFields() {
    var version: Int? = null
    /** 例: 2026-12-10T09:30。直す時だけ届く。 */
    var receivedAt: String? = null
}

/** 登録しようとする内容（入力チェックを通った後のもの）。状態と受けた日時は、利用者が決められない。 */
data class NewInquiry(
    val customerName: String?,
    val phone: String,
    val receivedBy: String? = null,
    val followUp: FollowUp = FollowUp(),
    val memo: String? = null,
    val requestDetail: String? = null,
    val budget: String? = null,
    val pickupDate: LocalDate? = null,
    val pickupTime: String? = null,
    val order: OrderDetails = OrderDetails(),
) {
    /** 登録した時の状態。書き足しと同じ決まり（全部そろえば、はじめから受付中）。 */
    fun status(): InquiryStatus = InquiryChange(
        customerName, phone, requestDetail, budget, pickupDate, pickupTime, order, followUp, memo,
    ).status()
}

/**
 * 画面から届く、登録の依頼。欄は書き足しと同じで、使う人の番号が付く。
 * ほかの項目（status・receivedAt など）が付いてきても読まない。
 */
class InquiryRequest : InquiryFields() {
    var staffId: Long? = null
}

/** エラーの返事。内部の情報（例外の名前・SQL など）は入れない。 */
data class ErrorBody(val message: String)
