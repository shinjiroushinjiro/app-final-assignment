package example.inquiry

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Clock
import java.time.Duration

// data class にしない（文字にした時に、パスワードが出ないように）
class SetupRequest {
    var password: String? = null
    var confirm: String? = null
}

class LoginRequest {
    var password: String? = null
}

enum class SessionState { SETUP, LOGGED_OUT, LOGGED_IN }

data class SessionBody(val state: SessionState)

/** 店長のログイン。ログアウトは、Spring Security の窓口（SecurityConfig）が受ける。 */
@RestController
@RequestMapping("/api")
class AuthController(
    private val store: PasswordStore,
    private val encoder: PasswordEncoder,
    private val contexts: SecurityContextRepository,
    private val clock: Clock,
    @Value("\${app.login.failure-delay:1s}") private val failureDelay: Duration,
) {
    /** 画面が、どの画面を出すかを決めるために聞く。 */
    @GetMapping("/session")
    fun session(authentication: Authentication?): SessionBody =
        SessionBody(
            when {
                authentication != null && authentication.isAuthenticated -> SessionState.LOGGED_IN
                store.find() == null -> SessionState.SETUP
                else -> SessionState.LOGGED_OUT
            },
        )

    /** 最初の設定。未設定の時だけ。設定した後は、ログインしてもらう。 */
    @PostMapping("/setup", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun setup(@RequestBody request: SetupRequest): ResponseEntity<Any> {
        if (store.find() != null) return alreadySet()
        val password = request.password.orEmpty()
        val message = when {
            // 半角の英数字・記号・空白だけ（入力の切り替え忘れで、ログインできなくならないように）
            password.any { it !in ' '..'~' } -> "半角の英数字と記号で入力してください"
            password.isBlank() || password.codePointCount(0, password.length) < MIN_LENGTH ->
                "パスワードは $MIN_LENGTH 文字以上にしてください"
            tooLong(password) -> "パスワードが長すぎます（半角で $MAX_BYTES 文字まで）"
            password != request.confirm -> "2 回の入力が合いません"
            else -> null
        }
        if (message != null) return ResponseEntity.badRequest().body(ErrorBody(message))
        val hash = checkNotNull(encoder.encode(password))
        return if (store.create(hash)) ResponseEntity.noContent().build() else alreadySet()
    }

    @PostMapping("/login", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun login(
        @RequestBody request: LoginRequest,
        servletRequest: HttpServletRequest,
        servletResponse: HttpServletResponse,
    ): ResponseEntity<Any> {
        val hash = store.find()
            ?: return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorBody("先にパスワードを設定してください"))
        val password = request.password.orEmpty()
        if (tooLong(password) || !encoder.matches(password, hash)) {
            // 締め出しはせず、少し待たせてから返す（要件定義書 9 章）
            Thread.sleep(failureDelay.toMillis())
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ErrorBody("パスワードが違います"))
        }

        // ログイン前の番号札（セッション ID）を使い回さない
        servletRequest.getSession(true)
        servletRequest.changeSessionId()
        servletRequest.session.setAttribute(SessionExpiryFilter.LOGIN_AT, clock.instant())

        val context = SecurityContextHolder.createEmptyContext()
        context.authentication = UsernamePasswordAuthenticationToken.authenticated("manager", null, emptyList())
        SecurityContextHolder.setContext(context)
        contexts.saveContext(context, servletRequest, servletResponse)
        return ResponseEntity.noContent().build()
    }

    private fun alreadySet(): ResponseEntity<Any> =
        ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorBody("パスワードは、すでに設定されています"))

    // BCrypt が読めるのは 72 バイトまで
    private fun tooLong(password: String): Boolean = password.toByteArray(Charsets.UTF_8).size > MAX_BYTES

    private companion object {
        const val MIN_LENGTH = 12
        const val MAX_BYTES = 72
    }
}
