package example.inquiry

import java.time.LocalDate
import java.time.LocalDateTime

/** 問い合わせの状態。DB の status の値と同じ名前（V1 の CHECK と合わせる）。画面の文字（保留など）は画面側で付ける。 */
enum class InquiryStatus { ON_HOLD, CONSULTING, ACCEPTED, DONE }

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
)

/** 書き足しで保存する内容（入力チェックを通った後のもの）。空の欄は null。 */
data class InquiryChange(
    val customerName: String?,
    val phone: String,
    val requestDetail: String?,
    val budget: String?,
    val pickupDate: LocalDate?,
    val pickupTime: String?,
) {
    /** 要件定義書 12 章: 全部そろえば受付中、抜けがあれば保留（支払い・カード・配達先の条件は段階 3 で足す）。 */
    fun status(): InquiryStatus =
        if (listOf(customerName, requestDetail, budget, pickupDate, pickupTime).all { it != null }) {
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
