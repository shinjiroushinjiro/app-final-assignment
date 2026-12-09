package example.inquiry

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
)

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
