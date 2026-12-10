package example.inquiry

import java.time.LocalDate
import java.time.format.DateTimeParseException

/** 書き足しの入力チェックの結果。 */
sealed interface ChangeValidationResult {
    data class Valid(val value: InquiryChange) : ChangeValidationResult
    data class Invalid(val message: String) : ChangeValidationResult
}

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
    const val DETAIL_MAX = 100
    const val BUDGET_MAX = 20
    const val TIME_MAX = 20

    // 半角の数字とハイフンだけ（全角は画面で半角に直す決まり。サーバーは通さない）
    private val phonePattern = Regex("^[0-9-]+$")

    // 改行・タブなどの制御文字
    private val controlChar = Regex("\\p{Cntrl}")

    // 受取日は「2026-12-24」の形だけ（DB の DATE に入る 4 けたの年）
    private val datePattern = Regex("^[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}$")

    fun validate(request: InquiryRequest): ValidationResult {
        val phone = request.phone?.trim().orEmpty()
        val name = request.name?.trim().orEmpty()

        phoneError(phone)?.let { return invalid(it) }
        textError("お名前", name, NAME_MAX)?.let { return invalid(it) }

        return ValidationResult.Valid(NewInquiry(customerName = name.ifEmpty { null }, phone = phone))
    }

    /** 書き足しの入力を確かめる。名前と電話番号の決まりは、登録と同じ。 */
    fun validateChange(request: InquiryUpdateRequest): ChangeValidationResult {
        val phone = request.phone?.trim().orEmpty()
        val name = request.name?.trim().orEmpty()
        val detail = request.requestDetail?.trim().orEmpty()
        val budget = request.budget?.trim().orEmpty()
        val date = request.pickupDate?.trim().orEmpty()
        val time = request.pickupTime?.trim().orEmpty()

        val error = phoneError(phone)
            ?: textError("お名前", name, NAME_MAX)
            ?: textError("用件", detail, DETAIL_MAX)
            ?: textError("予算", budget, BUDGET_MAX)
            ?: textError("受取の時刻", time, TIME_MAX)
        if (error != null) return ChangeValidationResult.Invalid(error)

        // 過ぎた日も登録できる（紙のメモを後で入力するため。要件定義書 9 章）
        val pickupDate = if (date.isEmpty()) {
            null
        } else {
            parseDate(date) ?: return ChangeValidationResult.Invalid("受取日が正しくありません")
        }

        return ChangeValidationResult.Valid(
            InquiryChange(
                customerName = name.ifEmpty { null },
                phone = phone,
                requestDetail = detail.ifEmpty { null },
                budget = budget.ifEmpty { null },
                pickupDate = pickupDate,
                pickupTime = time.ifEmpty { null },
            ),
        )
    }

    private fun phoneError(phone: String): String? {
        if (phone.isEmpty()) return "電話番号を入力してください"
        if (phone.length > PHONE_MAX) return "電話番号が長すぎます"
        if (!phonePattern.matches(phone)) return "電話番号は、数字とハイフンだけで入力してください"
        val digits = phone.count { it != '-' }
        if (digits < DIGITS_MIN || digits > DIGITS_MAX) return "電話番号の数字は、10〜11 けたで入力してください"
        return null
    }

    // 長さは、DB の列（VARCHAR）と同じ「文字の数」で数える（絵文字などは、1 文字として数える）
    private fun textError(label: String, value: String, max: Int): String? = when {
        value.codePointCount(0, value.length) > max -> "${label}は $max 文字までです"
        controlChar.containsMatchIn(value) -> "${label}に使えない文字があります"
        else -> null
    }

    private fun parseDate(value: String): LocalDate? {
        if (!datePattern.matches(value)) return null
        return try {
            LocalDate.parse(value)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    private fun invalid(message: String) = ValidationResult.Invalid(message)
}
