package example.inquiry

import jakarta.servlet.http.HttpServletRequest
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.dao.DataAccessException
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import java.time.Clock

/** 画面から呼ばれる窓口。中身の判断は Service に任せ、ここは「受けて、返す」だけ。 */
@RestController
@RequestMapping("/api/inquiries")
class InquiryController(private val service: InquiryService) {
    @PostMapping(consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun register(@RequestBody request: InquiryRequest): ResponseEntity<Any> =
        when (val result = service.register(request)) {
            is InquiryService.RegisterResult.Registered -> ResponseEntity.status(HttpStatus.CREATED).body(result.inquiry)
            is InquiryService.RegisterResult.Rejected -> ResponseEntity.badRequest().body(ErrorBody(result.message))
        }

    @GetMapping
    fun list(): List<Inquiry> = service.list()

    /** 書き足し。記録の内容を丸ごと受け取る（送られなかった欄は空になる）。 */
    @PutMapping("/{id}", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun update(@PathVariable id: Long, @RequestBody request: InquiryUpdateRequest): ResponseEntity<Any> =
        respond(service.update(id, request))

    /** 完了にする（支払いが「まだ」なら未払い）。 */
    @PostMapping("/{id}/complete", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun complete(@PathVariable id: Long, @RequestBody request: VersionRequest): ResponseEntity<Any> =
        respond(service.complete(id, request))

    /** 完了を取り消す。 */
    @PostMapping("/{id}/reopen", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun reopen(@PathVariable id: Long, @RequestBody request: VersionRequest): ResponseEntity<Any> =
        respond(service.reopen(id, request))

    /** 注文の取りやめ。 */
    @PostMapping("/{id}/cancel", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun cancel(@PathVariable id: Long, @RequestBody request: VersionRequest): ResponseEntity<Any> =
        respond(service.cancel(id, request))

    /** 記録を削除する（戻せない）。画面が持っている版の番号を付けて呼ぶ。 */
    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: Long, @RequestParam(required = false) version: Int?): ResponseEntity<Any> =
        when (val result = service.delete(id, version)) {
            InquiryService.DeleteResult.Deleted -> ResponseEntity.noContent().build()
            is InquiryService.DeleteResult.Rejected -> ResponseEntity.badRequest().body(ErrorBody(result.message))
            InquiryService.DeleteResult.Stale -> respond(InquiryService.UpdateResult.Stale)
            InquiryService.DeleteResult.Gone -> respond(InquiryService.UpdateResult.Gone)
        }

    private fun respond(result: InquiryService.UpdateResult): ResponseEntity<Any> =
        when (result) {
            is InquiryService.UpdateResult.Updated -> ResponseEntity.ok(result.inquiry)
            is InquiryService.UpdateResult.Rejected -> ResponseEntity.badRequest().body(ErrorBody(result.message))
            InquiryService.UpdateResult.Stale ->
                ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorBody("ほかで変更されています。読み直してください"))
            InquiryService.UpdateResult.Gone ->
                ResponseEntity.status(HttpStatus.NOT_FOUND).body(ErrorBody("この記録は削除されています"))
        }
}

/** 読めない JSON の時の返事。例外の中身（行・列・型の名前など）は返さない。 */
@RestControllerAdvice
class ApiErrorHandler {
    // 番号の所に数字でないものが来た時も、同じ返事にする
    @ExceptionHandler(HttpMessageNotReadableException::class, MethodArgumentTypeMismatchException::class)
    fun unreadable(): ResponseEntity<ErrorBody> =
        ResponseEntity.badRequest().body(ErrorBody("送られた内容を読み取れませんでした"))

    /**
     * DB が使えない時の返事（503）。例外の中身（SQL・接続先など）は、画面には返さず、サーバーの記録にだけ残す。
     * 書き込み（保存）と読み取り（読み込み）で、画面に出す文を分ける。
     */
    @ExceptionHandler(DataAccessException::class)
    fun databaseUnavailable(e: DataAccessException, request: HttpServletRequest): ResponseEntity<ErrorBody> {
        log.error("DB が使えません（{} {}）", request.method, request.requestURI, e)
        val message = if (request.method == "GET") {
            "いま読み込めません。しばらくしてから、もう一度お試しください"
        } else {
            "いま保存できません。しばらくしてから、もう一度お試しください"
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(ErrorBody(message))
    }

    private companion object {
        val log: Logger = LoggerFactory.getLogger(ApiErrorHandler::class.java)
    }
}

/** 時計。日本時間に固定する（試験では、決まった時刻の時計に差し替える）。 */
@Configuration
class ClockConfig {
    @Bean
    fun clock(): Clock = Clock.system(InquiryService.APP_ZONE)
}
