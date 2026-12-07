package dev.agypocket.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import dev.agypocket.app.data.model.LocalPermissionPreset
import dev.agypocket.app.util.MarkdownBlock
import dev.agypocket.app.util.MarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun parsesBoldItalicInlineCodeAndStrikethroughWithoutRawMarkers() {
        val styled = MarkdownParser.parseInline(
            "Normal **kalın** ve *italik* ile ***ikisi***, ~~çizili~~ ve `kod_parçası`"
        )

        assertFalse("Raw ** should not remain", styled.text.contains("**"))
        assertFalse("Raw ~~ should not remain", styled.text.contains("~~"))
        assertFalse("Raw backticks should not remain", styled.text.contains("`"))
        assertTrue(styled.text.contains("kalın"))
        assertTrue(styled.text.contains("italik"))
        assertTrue(styled.text.contains("ikisi"))
        assertTrue(styled.text.contains("çizili"))
        assertTrue(styled.text.contains("kod_parçası"))

        val boldStart = styled.text.indexOf("kalın")
        assertTrue(
            styled.spanStyles.any {
                it.start <= boldStart && it.end >= boldStart + "kalın".length &&
                    it.item.fontWeight == FontWeight.Bold
            }
        )

        val italicStart = styled.text.indexOf("italik")
        assertTrue(
            styled.spanStyles.any {
                it.start <= italicStart && it.end >= italicStart + "italik".length &&
                    it.item.fontStyle == FontStyle.Italic
            }
        )

        val strikeStart = styled.text.indexOf("çizili")
        assertTrue(
            styled.spanStyles.any {
                it.start <= strikeStart && it.end >= strikeStart + "çizili".length &&
                    it.item.textDecoration == TextDecoration.LineThrough
            }
        )

        val codeStart = styled.text.indexOf("kod_parçası")
        assertTrue(
            styled.spanStyles.any {
                it.start <= codeStart && it.end >= codeStart + "kod_parçası".length &&
                    it.item.fontFamily == FontFamily.Monospace
            }
        )
    }

    @Test
    fun preservesSnakeCaseIdentifiersWithoutTurningThemItalic() {
        val styled = MarkdownParser.parseInline("Değişken adı: my_local_variable_name")
        assertEquals("Değişken adı: my_local_variable_name", styled.text)
        assertTrue(styled.spanStyles.none { it.item.fontStyle == FontStyle.Italic })
    }

    @Test
    fun parsesHtmlColorSpansAndFontTags() {
        val styled = MarkdownParser.parseInline(
            """<span style="color: red; font-weight: bold">Kırmızı</span> ve <font color="#59B886">Yeşil</font>"""
        )

        assertEquals("Kırmızı ve Yeşil", styled.text)

        val redSpan = styled.spanStyles.firstOrNull { it.start == 0 && it.end == "Kırmızı".length }
        assertTrue("Expected bold red span", redSpan != null && redSpan.item.fontWeight == FontWeight.Bold)
        assertTrue("Expected non-unspecified color", redSpan!!.item.color != Color.Unspecified)

        val greenStart = styled.text.indexOf("Yeşil")
        val greenSpan = styled.spanStyles.firstOrNull {
            it.start <= greenStart && it.end >= greenStart + "Yeşil".length
        }
        assertEquals(Color(0xFF59B886), greenSpan?.item?.color)
    }

    @Test
    fun parsesAnsiColorAndBoldSequences() {
        val raw = "\u001B[1;31mHata:\u001B[0m \u001B[38;2;89;184;134mTamam\u001B[0m"
        val styled = MarkdownParser.parseInline(raw)

        assertEquals("Hata: Tamam", styled.text)
        assertFalse(styled.text.contains("\u001B"))

        val errSpan = styled.spanStyles.first { it.start == 0 }
        assertEquals(FontWeight.Bold, errSpan.item.fontWeight)
        assertTrue(errSpan.item.color != Color.Unspecified)

        val okStart = styled.text.indexOf("Tamam")
        val okSpan = styled.spanStyles.first { it.start == okStart }
        assertEquals(Color(89, 184, 134), okSpan.item.color)
    }

    @Test
    fun parsesHeadingsListsQuotesTablesAndStreamingCodeBlocks() {
        val md = """
            ## Özet
            - [x] **İlk görev**
            - Normal madde
            1. Birinci adım
            > Önemli not
            | Ad | Durum |
            | --- | --- |
            | Test | Geçti |
            ---
            ```kotlin
            val x = 42
        """.trimIndent()

        val blocks = MarkdownParser.parseBlocks(md)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertEquals(2, (blocks[0] as MarkdownBlock.Heading).level)

        val taskItem = blocks[1] as MarkdownBlock.BulletItem
        assertEquals(true, taskItem.checked)
        assertEquals("**İlk görev**", taskItem.text)

        assertTrue(blocks[2] is MarkdownBlock.BulletItem)
        assertTrue(blocks[3] is MarkdownBlock.NumberedItem)
        assertTrue(blocks[4] is MarkdownBlock.Blockquote)

        val table = blocks[5] as MarkdownBlock.Table
        assertEquals(listOf("Ad", "Durum"), table.headers)
        assertEquals(listOf(listOf("Test", "Geçti")), table.rows)

        assertTrue(blocks[6] is MarkdownBlock.HorizontalRule)

        val code = blocks[7] as MarkdownBlock.CodeBlock
        assertEquals("kotlin", code.lang)
        assertEquals("val x = 42", code.code)
    }

    @Test
    fun localPermissionPresetMappingMatchesOfficialSettings() {
        assertEquals(LocalPermissionPreset.DEFAULT, LocalPermissionPreset.fromId(null))
        assertEquals(LocalPermissionPreset.REQUEST_REVIEW, LocalPermissionPreset.fromId("request-review"))
        assertEquals(LocalPermissionPreset.AUTO, LocalPermissionPreset.fromId("auto"))

        val turbo = LocalPermissionPreset.fromId("turbo")
        assertEquals(LocalPermissionPreset.TURBO, turbo)
        assertEquals("always-proceed", turbo.toolPermission)
        assertTrue(turbo.skipPermissionsFlag)
        assertTrue(turbo.defaultAllowNonWorkspace)
    }
}
