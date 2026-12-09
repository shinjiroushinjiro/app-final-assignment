package example.inquiry

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/** 動作確認用の窓口。データも内部の情報も返さない。 */
@RestController
class HealthController {
    @GetMapping("/api/health", produces = ["text/plain;charset=UTF-8"])
    fun health(): String = "動いています"
}
