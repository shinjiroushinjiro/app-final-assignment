package example.inquiry

import java.time.LocalDate
import java.time.LocalDateTime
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
    const val NAME_MAX = 40 // 使う人の名前

    // お客様の名前は、一覧で 1 行に読める長さまで（DB の列は 40 のまま。前からある長い名前は読めて、保存の時に直してもらう）
    const val CUSTOMER_NAME_MAX = 10
    const val PHONE_MAX = 20
    private const val DIGITS_MIN = 10
    private const val DIGITS_MAX = 11
    const val DETAIL_MAX = 100
    const val BUDGET_MAX = 20
    const val TIME_MAX = 20
    const val CARD_MAX = 100
    const val PREFECTURE_MAX = 10
    const val CITY_MAX = 100
    const val BUILDING_MAX = 100
    private val postalPattern = Regex("^[0-9]{3}-?[0-9]{4}$")

    // 半角の数字とハイフンだけ（全角は画面で半角に直す決まり。サーバーは通さない）
    private val phonePattern = Regex("^[0-9-]+$")

    // 改行・タブなどの制御文字
    private val controlChar = Regex("\\p{Cntrl}")
    const val MEMO_MAX = 500

    // 受取日は「2026-12-24」の形だけ（DB の DATE に入る 4 けたの年）
    private val datePattern = Regex("^[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}$")

    /** 登録の入力を確かめる。欄の決まりは、書き足しと同じ。 */
    fun validate(request: InquiryRequest): ValidationResult =
        when (val checked = validateFields(request, receivedAtText = null)) {
            is ChangeValidationResult.Invalid -> invalid(checked.message)
            is ChangeValidationResult.Valid -> with(checked.value) {
                ValidationResult.Valid(
                    NewInquiry(
                        customerName, phone, followUp = followUp, memo = memo, requestDetail = requestDetail,
                        budget = budget, pickupDate = pickupDate, pickupTime = pickupTime, order = order,
                    ),
                )
            }
        }

    /** 書き足しの入力を確かめる。 */
    fun validateChange(request: InquiryUpdateRequest): ChangeValidationResult =
        validateFields(request, request.receivedAt)

    private fun validateFields(request: InquiryFields, receivedAtText: String?): ChangeValidationResult {
        val phone = request.phone?.trim().orEmpty()
        val name = request.name?.trim().orEmpty()
        val detail = request.requestDetail?.trim().orEmpty()
        val budget = request.budget?.trim().orEmpty()
        val date = request.pickupDate?.trim().orEmpty()
        val time = request.pickupTime?.trim().orEmpty()
        val callMemo = memoOf(request.callMemo)
        val memo = memoOf(request.memo)

        val error = phoneError(phone)
            ?: memoError("電話のメモ", callMemo)
            ?: memoError("メモ", memo)
            ?: textError("お名前", name, CUSTOMER_NAME_MAX)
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

        // 受けた日時は、直す時だけ届く（未来かどうかは、時計を持つ InquiryService で確かめる）
        val receivedAt = receivedAtText?.let {
            parseDateTime(it) ?: return ChangeValidationResult.Invalid("受けた日時が正しくありません")
        }

        val order = when (val checked = validateOrder(request)) {
            is OrderResult.Invalid -> return ChangeValidationResult.Invalid(checked.message)
            is OrderResult.Valid -> checked.value
        }

        return ChangeValidationResult.Valid(
            InquiryChange(
                customerName = name.ifEmpty { null },
                phone = phone,
                requestDetail = detail.ifEmpty { null },
                budget = budget.ifEmpty { null },
                pickupDate = pickupDate,
                pickupTime = time.ifEmpty { null },
                order = order,
                followUp = FollowUp(request.consulting == true, request.callRequested == true, callMemo.ifEmpty { null }),
                memo = memo.ifEmpty { null },
                receivedAt = receivedAt,
            ),
        )
    }

    private sealed interface OrderResult {
        data class Valid(val value: OrderDetails) : OrderResult
        data class Invalid(val message: String) : OrderResult
    }

    private fun validateOrder(request: InquiryFields): OrderResult {
        val way = request.receiveWay?.trim().orEmpty()
        val method = request.paymentMethod?.trim().orEmpty()
        val receiveWay = ReceiveWay.entries.find { it.name == way }
        val paymentMethod = PaymentMethod.entries.find { it.name == method }
        if (way.isNotEmpty() && receiveWay == null) return OrderResult.Invalid("受け取り方が正しくありません")
        if (method.isNotEmpty() && paymentMethod == null) return OrderResult.Invalid("支払い方法が正しくありません")

        val card = request.cardMessage?.trim().orEmpty()
        val noCard = request.noCard == true
        textError("メッセージカード", card, CARD_MAX)?.let { return OrderResult.Invalid(it) }
        // 打った文面が黙って消えないように、両方は受け付けない
        if (noCard && card.isNotEmpty()) return OrderResult.Invalid("メッセージカードか「カードなし」の、どちらかにしてください")

        val base = OrderDetails(
            receiveWay = receiveWay,
            paymentMethod = paymentMethod,
            paid = request.paid == true,
            cardMessage = card.ifEmpty { null },
        )
        // 届け先は、配達の時だけ持つ（要らない住所を残さない）
        if (receiveWay != ReceiveWay.DELIVERY) return OrderResult.Valid(base)

        val postal = request.postalCode?.trim().orEmpty()
        val prefecture = request.prefecture?.trim().orEmpty()
        val city = request.city?.trim().orEmpty()
        val building = request.building?.trim().orEmpty()
        if (postal.isNotEmpty() && !postalPattern.matches(postal)) {
            return OrderResult.Invalid("郵便番号は、7 けたの数字で入力してください")
        }
        val error = textError("都道府県", prefecture, PREFECTURE_MAX)
            ?: textError("市区町村と番地", city, CITY_MAX)
            ?: textError("建物名", building, BUILDING_MAX)
        if (error != null) return OrderResult.Invalid(error)

        return OrderResult.Valid(
            base.copy(
                postalCode = postal.ifEmpty { null },
                prefecture = prefecture.ifEmpty { null },
                city = city.ifEmpty { null },
                building = building.ifEmpty { null },
            ),
        )
    }

    /** 使う人の名前（前後の空白を除いた後の値）の誤り。無ければ null。 */
    fun staffNameError(name: String): String? =
        if (name.isEmpty()) "名前を入力してください" else textError("名前", name, NAME_MAX)

    private fun phoneError(phone: String): String? {
        if (phone.isEmpty()) return "電話番号を入力してください"
        if (phone.length > PHONE_MAX) return "電話番号が長すぎます"
        if (!phonePattern.matches(phone)) return "電話番号は、数字とハイフンだけで入力してください"
        // 国内の番号は 0 で始まる。打ち間違い（9999… など）を保存しない
        val numbers = phone.replace("-", "")
        if (numbers.isNotEmpty() && !numbers.startsWith("0")) return "電話番号は、0 で始まる番号を入力してください"
        val digits = numbers.length
        if (digits < DIGITS_MIN || digits > DIGITS_MAX) return "電話番号の数字は、10〜11 けたで入力してください"
        return null
    }

    // 長さは、DB の列（VARCHAR）と同じ「文字の数」で数える（絵文字などは、1 文字として数える）
    private fun textError(label: String, value: String, max: Int): String? = when {
        value.codePointCount(0, value.length) > max -> "${label}は $max 文字までです"
        controlChar.containsMatchIn(value) -> "${label}に使えない文字があります"
        else -> null
    }

    // メモは改行できる。改行の書き方は 1 つにそろえる
    private fun memoOf(value: String?) = value.orEmpty().replace("\r\n", "\n").trim()

    private fun memoError(label: String, memo: String) = textError(label, memo.replace("\n", ""), MEMO_MAX)
        ?: if (memo.codePointCount(0, memo.length) > MEMO_MAX) "${label}は $MEMO_MAX 文字までです" else null

    private val dateTimePattern = Regex("^[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}$")

    private fun parseDateTime(value: String): LocalDateTime? {
        if (!dateTimePattern.matches(value)) return null
        return try {
            LocalDateTime.parse(value)
        } catch (e: DateTimeParseException) {
            null
        }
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
