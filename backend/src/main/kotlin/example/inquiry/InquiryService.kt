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

    sealed interface UpdateResult {
        data class Updated(val inquiry: Inquiry) : UpdateResult
        data class Rejected(val message: String) : UpdateResult

        /** 画面が持っている内容が古い（ほかの所で先に保存された）。 */
        data object Stale : UpdateResult

        /** 記録が無い（削除された）。 */
        data object Gone : UpdateResult
    }

    fun update(id: Long, request: InquiryUpdateRequest): UpdateResult {
        val version = request.version ?: return UpdateResult.Rejected("送られた内容を読み取れませんでした")
        val change = when (val checked = InquiryValidation.validateChange(request)) {
            is ChangeValidationResult.Invalid -> return UpdateResult.Rejected(checked.message)
            is ChangeValidationResult.Valid -> checked.value
        }
        // 版の番号の確かめと書き換えは、1 つの SQL で行う（間に別の保存が入らない）
        val updated = store.update(id, version, change, change.status())
        val current = store.find(id) ?: return UpdateResult.Gone
        return if (updated) UpdateResult.Updated(current) else UpdateResult.Stale
    }

    fun list(): List<Inquiry> = store.listNewestFirst(LIST_LIMIT)

    companion object {
        /** 要件定義書 9-2 章: 件数は 1,000 件まで */
        const val LIST_LIMIT = 1000

        /** 時刻と「今日」は日本時間（9 章）。サーバーを置く場所の時計に左右されない。 */
        val APP_ZONE: ZoneId = ZoneId.of("Asia/Tokyo")
    }
}
