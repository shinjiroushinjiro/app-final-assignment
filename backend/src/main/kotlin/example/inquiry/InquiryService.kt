package example.inquiry

import org.springframework.stereotype.Service
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 登録の流れ: 入力を確かめる → 受けた日時を日本時間で決める → 保存する。 */
@Service
class InquiryService(
    private val store: InquiryStore,
    private val clock: Clock,
) {
    sealed interface RegisterResult {
        data class Registered(val inquiry: Inquiry) : RegisterResult
        data class Rejected(val message: String) : RegisterResult
    }

    fun register(request: InquiryRequest): RegisterResult =
        when (val checked = InquiryValidation.validate(request)) {
            is ValidationResult.Invalid -> RegisterResult.Rejected(checked.message)
            // 受けた日時は、利用者の入力ではなく、サーバーの時計（日本時間）で決める
            // DB の日時は秒までなので、秒までに切る（返事と、後で読む一覧が同じ値になる）
            is ValidationResult.Valid -> RegisterResult.Registered(
                store.add(checked.value, LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS)),
            )
        }

    fun list(): List<Inquiry> = store.listNewestFirst(LIST_LIMIT)

    companion object {
        /** 要件定義書 9-2 章: 件数は 1,000 件まで */
        const val LIST_LIMIT = 1000

        /** 時刻と「今日」は日本時間（9 章）。サーバーを置く場所の時計に左右されない。 */
        val APP_ZONE: ZoneId = ZoneId.of("Asia/Tokyo")
    }
}
