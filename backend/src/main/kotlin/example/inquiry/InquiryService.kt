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
    private val staff: StaffStore,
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
            is ValidationResult.Valid -> {
                // 名前は画面から受け取らず、番号からサーバーで引く
                val receivedBy = request.staffId?.let { id ->
                    staff.list().find { it.id == id }?.name
                        ?: return RegisterResult.Rejected("使う人の名前が見つかりません。左上で選び直してください")
                }
                RegisterResult.Registered(
                    store.add(
                        checked.value.copy(receivedBy = receivedBy),
                        LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS),
                    ),
                )
            }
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
        val version = request.version ?: return UpdateResult.Rejected(UNREADABLE)
        val change = when (val checked = InquiryValidation.validateChange(request)) {
            is ChangeValidationResult.Invalid -> return UpdateResult.Rejected(checked.message)
            is ChangeValidationResult.Valid -> checked.value
        }
        // まだ受けていない日時にはできない
        if (change.receivedAt?.isAfter(LocalDateTime.now(clock)) == true) {
            return UpdateResult.Rejected("受けた日時に、先の日時は入れられません")
        }
        return rewrite(id, version) { before ->
            // 取りやめた記録は、直しても「完了」のまま（支払いが「まだ」でも、未払いにしない）
            val status = if (before.cancelled) before.status else change.statusAfterSave(before.status)
            store.update(id, version, change, status)
        }
    }

    /** 完了ボタン: 受付中だけ。支払いが「まだ」なら、完了にせず未払いにする（要件定義書 12 章）。 */
    fun complete(id: Long, request: VersionRequest): UpdateResult {
        val version = request.version ?: return UpdateResult.Rejected(UNREADABLE)
        return rewrite(id, version) { before ->
            if (before.status != InquiryStatus.ACCEPTED) return UpdateResult.Rejected("この状態では、完了にできません")
            val next = if (before.order.paid) InquiryStatus.DONE else InquiryStatus.UNPAID
            store.changeStatus(id, version, next)
        }
    }

    /** 完了を取り消す: 完了と未払いから、中身で決まる受付中か保留に戻す。 */
    fun reopen(id: Long, request: VersionRequest): UpdateResult {
        val version = request.version ?: return UpdateResult.Rejected(UNREADABLE)
        return rewrite(id, version) { before ->
            if (before.status != InquiryStatus.DONE && before.status != InquiryStatus.UNPAID) {
                return UpdateResult.Rejected("この状態では、取り消せません")
            }
            store.changeStatus(id, version, before.asChange().status())
        }
    }

    /** 注文の取りやめ: まだ渡していない記録（保留・受付中・相談中）を、印を付けて完了にする。 */
    fun cancel(id: Long, request: VersionRequest): UpdateResult {
        val version = request.version ?: return UpdateResult.Rejected(UNREADABLE)
        return rewrite(id, version) { before ->
            if (before.status == InquiryStatus.DONE || before.status == InquiryStatus.UNPAID) {
                return UpdateResult.Rejected("この状態では、取りやめにできません")
            }
            store.changeStatus(id, version, InquiryStatus.DONE, cancelled = true)
        }
    }

    sealed interface DeleteResult {
        data object Deleted : DeleteResult
        data class Rejected(val message: String) : DeleteResult
        data object Stale : DeleteResult
        data object Gone : DeleteResult
    }

    /** 本当に消す（戻せない）。画面で見ていた内容と違う時は、消さない。 */
    fun delete(id: Long, version: Int?): DeleteResult {
        if (version == null) return DeleteResult.Rejected(UNREADABLE)
        if (store.delete(id, version)) return DeleteResult.Deleted
        return if (store.find(id) == null) DeleteResult.Gone else DeleteResult.Stale
    }

    /**
     * 画面が持っている版の番号が今と同じ時だけ、書き換える。
     * 書き換え（[write]）の SQL も版の番号を条件にするので、読んだ後に別の保存が入っても上書きしない。
     */
    private inline fun rewrite(id: Long, version: Int, write: (Inquiry) -> Boolean): UpdateResult {
        val before = store.find(id) ?: return UpdateResult.Gone
        if (before.version != version) return UpdateResult.Stale
        val written = write(before)
        val current = store.find(id) ?: return UpdateResult.Gone
        return if (written) UpdateResult.Updated(current) else UpdateResult.Stale
    }

    fun list(): List<Inquiry> = store.listNewestFirst(LIST_LIMIT)

    companion object {
        /** 要件定義書 9-2 章: 件数は 1,000 件まで */
        const val LIST_LIMIT = 1000

        private const val UNREADABLE = "送られた内容を読み取れませんでした"

        /** 時刻と「今日」は日本時間（9 章）。サーバーを置く場所の時計に左右されない。 */
        val APP_ZONE: ZoneId = ZoneId.of("Asia/Tokyo")
    }
}
