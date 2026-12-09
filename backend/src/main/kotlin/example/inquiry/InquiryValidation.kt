package example.inquiry

/** 入力チェックの結果。 */
sealed interface ValidationResult {
    data class Valid(val value: NewInquiry) : ValidationResult
    data class Invalid(val message: String) : ValidationResult
}

/**
 * 登録の入力を、サーバー側で確かめる（画面で確かめても、サーバーは必ず確かめる）。
 * 決まりは要件定義書 9 章のとおり。メッセージは、そのまま画面に出せる短い日本語。
 */
object InquiryValidation {
    const val NAME_MAX = 40
    const val PHONE_MAX = 20
    private const val DIGITS_MIN = 10
    private const val DIGITS_MAX = 11

    // 半角の数字とハイフンだけ（全角は画面で半角に直す決まり。サーバーは通さない）
    private val phonePattern = Regex("^[0-9-]+$")

    // 改行・タブなどの制御文字
    private val controlChar = Regex("\\p{Cntrl}")

    fun validate(request: InquiryRequest): ValidationResult {
        val phone = request.phone?.trim().orEmpty()
        val name = request.name?.trim().orEmpty()

        if (phone.isEmpty()) return invalid("電話番号を入力してください")
        if (phone.length > PHONE_MAX) return invalid("電話番号が長すぎます")
        if (!phonePattern.matches(phone)) return invalid("電話番号は、数字とハイフンだけで入力してください")
        val digits = phone.count { it != '-' }
        if (digits < DIGITS_MIN || digits > DIGITS_MAX) return invalid("電話番号の数字は、10〜11 けたで入力してください")

        // 長さは、DB の列（VARCHAR(40)）と同じ「文字の数」で数える（絵文字などは、1 文字として数える）
        if (name.codePointCount(0, name.length) > NAME_MAX) return invalid("お名前は 40 文字までです")
        if (controlChar.containsMatchIn(name)) return invalid("お名前に使えない文字があります")

        return ValidationResult.Valid(NewInquiry(customerName = name.ifEmpty { null }, phone = phone))
    }

    private fun invalid(message: String) = ValidationResult.Invalid(message)
}
