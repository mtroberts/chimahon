package chimahon.novel.audiobook

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SrtParserTest {
    @Test
    fun `cues retain word breaks and sort by time across irregular SRT blocks`() {
        val input = "\uFEFF2\r\n00:01:00,400 --> 00:01:02,6\r\n<i>明日</i>\r\n \r\n" +
            "1\n00:00:00.05 --> 00:00:02,500\nHello\nworld\n\n00:01:00,000 --> 00:00:59,000\nx"

        SrtParser.parse(input) shouldBe listOf(
            SrtLine(0, 50, 2500, "Hello world"),
            SrtLine(1, 60400, 62600, "明日"),
        )
    }

    @Test
    fun `chapter matching ignores typographic differences in dialogue`() {
        "「明日 は晴れ！」".audiobookMatchText() shouldBe "明日は晴れ"
    }
}
