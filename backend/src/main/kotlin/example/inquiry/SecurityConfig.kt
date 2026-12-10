package example.inquiry

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.security.web.context.SecurityContextHolderFilter
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.web.filter.OncePerRequestFilter
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** ログインの守り。宛先と呼び出し元の確かめ（LocalOnlyGuardFilter）は、これより前に動く。 */
@Configuration
@EnableWebSecurity
class SecurityConfig {
    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    @Bean
    fun securityContextRepository(): SecurityContextRepository = HttpSessionSecurityContextRepository()

    @Bean
    fun securityFilterChain(http: HttpSecurity, contexts: SecurityContextRepository, clock: Clock): SecurityFilterChain {
        http.securityContext { it.securityContextRepository(contexts) }
        // 別のサイトからの書き換えを防ぐ合言葉（CSRF 対策）。画面が読めるクッキーで渡し、見出しで返してもらう
        http.csrf { it.spa() }
        http.authorizeHttpRequests {
            it.requestMatchers("/api/session", "/api/setup", "/api/login", "/error").permitAll()
            it.anyRequest().authenticated()
        }
        http.exceptionHandling {
            it.authenticationEntryPoint { _, response, _ ->
                response.status = HttpStatus.UNAUTHORIZED.value()
                response.contentType = "application/json;charset=UTF-8"
                response.writer.write("""{"message":"ログインしてください"}""")
            }
        }
        http.logout {
            it.logoutUrl("/api/logout")
            it.logoutSuccessHandler(HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
        }
        // 使わない入り口は閉じる
        http.formLogin { it.disable() }
        http.httpBasic { it.disable() }
        http.requestCache { it.disable() }
        // 部品（@Component）にしない（守りの列の外で、もう一度動かないように）
        http.addFilterAfter(SessionExpiryFilter(clock), SecurityContextHolderFilter::class.java)
        return http.build()
    }
}

/** ログインした時から 12 時間で切る（使い続けていても切る）。 */
class SessionExpiryFilter(private val clock: Clock) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val session = request.getSession(false)
        val loginAt = session?.getAttribute(LOGIN_AT) as? Instant
        if (loginAt != null && !clock.instant().isBefore(loginAt.plus(LIFETIME))) {
            session.invalidate()
            SecurityContextHolder.clearContext()
        }
        filterChain.doFilter(request, response)
    }

    companion object {
        const val LOGIN_AT = "loginAt"
        val LIFETIME: Duration = Duration.ofHours(12)
    }
}
