package example.inquiry

import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

class StaffRequest {
    var name: String? = null
}

/** 使う人の名前の追加・編集・削除。ログインしていれば誰でもできる（要件定義書 12 章）。どれも、変えた後の一覧を返す。 */
@RestController
@RequestMapping("/api/staff")
class StaffController(private val store: StaffStore) {
    @GetMapping
    fun list(): List<Staff> = store.list()

    @PostMapping(consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun add(@RequestBody request: StaffRequest): ResponseEntity<Any> =
        save(request, id = null) { name -> if (store.add(name)) null else bad(FULL) }

    @PutMapping("/{id}", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun rename(@PathVariable id: Long, @RequestBody request: StaffRequest): ResponseEntity<Any> =
        save(request, id) { name -> if (store.rename(id, name)) null else gone() }

    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: Long): ResponseEntity<Any> {
        val target = store.list().find { it.id == id } ?: return gone()
        if (target.manager) return bad("店長は消せません")
        return if (store.delete(id)) ResponseEntity.ok(store.list()) else gone()
    }

    private inline fun save(
        request: StaffRequest,
        id: Long?,
        write: (String) -> ResponseEntity<Any>?,
    ): ResponseEntity<Any> {
        val name = request.name?.trim().orEmpty()
        InquiryValidation.staffNameError(name)?.let { return bad(it) }
        if (store.list().any { it.name == name && it.id != id }) return bad(SAME_NAME)
        return try {
            write(name) ?: ResponseEntity.ok(store.list())
        } catch (_: DuplicateKeyException) {
            bad("ほかで変更されています。読み直してください")
        }
    }

    private fun bad(message: String): ResponseEntity<Any> = ResponseEntity.badRequest().body(ErrorBody(message))

    private fun gone(): ResponseEntity<Any> =
        ResponseEntity.status(HttpStatus.NOT_FOUND).body(ErrorBody("この名前は削除されています"))

    private companion object {
        const val FULL = "使う人は 5 人までです"
        const val SAME_NAME = "同じ名前があります"
    }
}
