package example.inquiry

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * 外のサイトからの呼び出しを断る門番。
 * - 宛先（Host）が 127.0.0.1・localhost 以外なら断る（DNS リバインディングへの備え）。
 * - 書き込み（GET・HEAD・OPTIONS 以外）は、呼び出し元（Origin）が、許した画面のものか確かめる。
 *   Origin が無い書き込みも断る。このアプリは、許したブラウザーの画面からの書き込みだけを受け付ける。
 *   GET などは Origin を確かめないので、GET の窓口ではデータを変えない。
 * 断る時の返事は、理由などの情報を含めない。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class LocalOnlyGuardFilter : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        if (!isAllowedHost(request.getHeader("Host")) || !isAllowedOrigin(request)) {
            response.status = HttpServletResponse.SC_FORBIDDEN
            return
        }
        filterChain.doFilter(request, response)
    }

    private fun isAllowedHost(hostHeader: String?): Boolean {
        if (hostHeader == null) return false
        // 「名前:番号」の名前の部分だけを見る。[::1] のような形は、許していないので断る。
        val name = hostHeader.substringBefore(':').lowercase()
        return name in ALLOWED_HOSTS
    }

    private fun isAllowedOrigin(request: HttpServletRequest): Boolean {
        if (request.method in SAFE_METHODS) return true
        val origin = request.getHeader("Origin") ?: return false
        return origin in ALLOWED_ORIGINS
    }

    companion object {
        val ALLOWED_HOSTS = setOf("127.0.0.1", "localhost")
        private val ALLOWED_PORTS = listOf(5173, 8080) // 画面（Vite）と API
        val ALLOWED_ORIGINS: Set<String> =
            ALLOWED_HOSTS.flatMap { host -> ALLOWED_PORTS.map { port -> "http://$host:$port" } }.toSet()
        private val SAFE_METHODS = setOf("GET", "HEAD", "OPTIONS")
    }
}
