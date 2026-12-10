package example.inquiry

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class InquiryValidationTest {
    private fun request(name: String?, phone: String?) = InquiryRequest().also {
        it.name = name
        it.phone = phone
    }

    private fun valid(name: String?, phone: String?): NewInquiry =
        assertIs<ValidationResult.Valid>(InquiryValidation.validate(request(name, phone))).value

    private fun invalidMessage(name: String?, phone: String?): String =
        assertIs<ValidationResult.Invalid>(InquiryValidation.validate(request(name, phone))).message

    @Test
    fun `電話番号だけで通る。名前は無しになる`() {
        assertEquals(NewInquiry(null, "090-0000-0000"), valid(null, "090-0000-0000"))
        assertEquals(NewInquiry(null, "09000000000"), valid("", "09000000000"))
        assertEquals(NewInquiry(null, "09000000000"), valid("   ", "09000000000"))
    }

    @Test
    fun `前後の空白は取る`() {
        assertEquals(NewInquiry("花子", "0312345678"), valid("  花子 ", " 0312345678\t"))
    }

    @Test
    fun `電話番号が無い・空は断る`() {
        assertEquals("電話番号を入力してください", invalidMessage("花子", null))
        assertEquals("電話番号を入力してください", invalidMessage("花子", ""))
        assertEquals("電話番号を入力してください", invalidMessage("花子", "   "))
    }

    @Test
    fun `数字とハイフン以外は断る`() {
        val bad = listOf(
            "abc", "090-0000-000a", "０９０００００００００", "090 0000 0000", "+81 90 0000 0000",
            "090.0000.0000", "<script>", "090-0000\n0000",
        )
        for (phone in bad) {
            assertEquals("電話番号は、数字とハイフンだけで入力してください", invalidMessage(null, phone), phone)
        }
    }

    @Test
    fun `SQL を混ぜた文字列は断る（長さか文字の種類で）`() {
        // 20 文字を超えるので「長すぎます」で断られる。短くしても、文字の種類で断られる
        invalidMessage(null, "0900000000'; DROP TABLE inquiries;--")
        assertEquals("電話番号は、数字とハイフンだけで入力してください", invalidMessage(null, "1'; DROP--"))
    }

    @Test
    fun `前後の改行は空白として取るが、途中の改行は断る`() {
        assertEquals("09000000000", valid(null, "09000000000\n").phone)
    }

    @Test
    fun `数字の数は 10 から 11 まで`() {
        assertEquals("電話番号の数字は、10〜11 けたで入力してください", invalidMessage(null, "090000000"))
        assertEquals("電話番号の数字は、10〜11 けたで入力してください", invalidMessage(null, "---------------"))
        assertEquals("電話番号の数字は、10〜11 けたで入力してください", invalidMessage(null, "090000000000"))
        valid(null, "0900000000")
        valid(null, "09000000000")
        valid(null, "0-9-0-0-0-0-0-0-0-0")
    }

    @Test
    fun `電話番号が 20 文字を超えたら断る`() {
        assertEquals("電話番号が長すぎます", invalidMessage(null, "0-9-0-0-0-0-0-0-0-0-0"))
    }

    @Test
    fun `0 で始まらない電話番号は断る`() {
        for (phone in listOf("99999999999", "999-9999-9999", "1234567890", "-1234567890")) {
            assertEquals("電話番号は、0 で始まる番号を入力してください", invalidMessage(null, phone), phone)
        }
    }

    @Test
    fun `お客様の名前は 10 文字まで`() {
        valid("あ".repeat(10), "09000000000")
        assertEquals("お名前は 10 文字までです", invalidMessage("あ".repeat(11), "09000000000"))
    }

    @Test
    fun `名前の長さは、絵文字も 1 文字として数える（DB の列と同じ数え方）`() {
        valid("😀".repeat(10), "09000000000")
        assertEquals("お名前は 10 文字までです", invalidMessage("😀".repeat(11), "09000000000"))
    }

    @Test
    fun `名前の改行・制御文字は断る`() {
        assertEquals("お名前に使えない文字があります", invalidMessage("花\n子", "09000000000"))
        assertEquals("お名前に使えない文字があります", invalidMessage("花\u0000子", "09000000000"))
    }

    @Test
    fun `名前は、記号が入っていても、そのまま通す（表示側で無害にする）`() {
        assertEquals("<b>花子</b>", valid("<b>花子</b>", "09000000000").customerName)
    }
}
