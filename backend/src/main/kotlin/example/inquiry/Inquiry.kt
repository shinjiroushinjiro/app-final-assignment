package example.inquiry

import com.fasterxml.jackson.annotation.JsonUnwrapped
import java.time.LocalDate
import java.time.LocalDateTime

/** 問い合わせの状態。DB の status の値と同じ名前（V1 の CHECK と合わせる）。画面の文字（保留など）は画面側で付ける。 */
enum class InquiryStatus { ON_HOLD, CONSULTING, ACCEPTED, DONE }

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
    val noCard: Boolean = false,
) {
    /** 受付中に必要な欄がそろっているか。支払いが「まだ」でもよい。郵便番号と建物名は無くてもよい。 */
    fun complete(): Boolean =
        receiveWay != null && paymentMethod != null && (cardMessage != null || noCard) &&
            (receiveWay != ReceiveWay.DELIVERY || (prefecture != null && city != null))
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
)

/** 書き足しで保存する内容（入力チェックを通った後のもの）。空の欄は null。 */
data class InquiryChange(
    val customerName: String?,
    val phone: String,
    val requestDetail: String?,
    val budget: String?,
    val pickupDate: LocalDate?,
    val pickupTime: String?,
    val order: OrderDetails = OrderDetails(),
) {
    /** 要件定義書 7・12 章: メモ以外が全部そろえば受付中、抜けがあれば保留。 */
    fun status(): InquiryStatus =
        if (listOf(customerName, requestDetail, budget, pickupDate, pickupTime).all { it != null } && order.complete()) {
            InquiryStatus.ACCEPTED
        } else {
            InquiryStatus.ON_HOLD
        }
}

/** 画面から届く、書き足しの依頼。状態と受けた日時は読まない（利用者が決められない）。 */
class InquiryUpdateRequest {
    var version: Int? = null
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
}

/** 登録しようとする内容（入力チェックを通った後のもの）。状態と受けた日時は、利用者が決められない。 */
data class NewInquiry(
    val customerName: String?,
    val phone: String,
)

/**
 * 画面から届く、登録の依頼。
 * 受け取る項目は name と phone だけ。ほかの項目（status・receivedAt など）が付いてきても読まない。
 */
class InquiryRequest {
    var name: String? = null
    var phone: String? = null
}

/** エラーの返事。内部の情報（例外の名前・SQL など）は入れない。 */
data class ErrorBody(val message: String)
