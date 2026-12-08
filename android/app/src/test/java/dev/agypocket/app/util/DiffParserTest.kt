package dev.agypocket.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffParserTest {

    @Test
    fun `parses files hunks and line counts`() {
        val raw = """
            diff --git a/app.kt b/app.kt
            index 1111111..2222222 100644
            --- a/app.kt
            +++ b/app.kt
            @@ -1,3 +1,4 @@
             fun main() {
            -    println("old")
            +    println("new")
            +    println("second")
             }
        """.trimIndent()

        val result = DiffParser.parse(raw)

        assertEquals(1, result.files.size)
        assertEquals(2, result.additions)
        assertEquals(1, result.deletions)
        val file = result.files.first()
        assertEquals("app.kt", file.displayPath)
        assertEquals(1, file.hunks.size)
        assertEquals(2, file.additions)
        assertEquals(1, file.deletions)

        val removed = result.lines.first { it.type == DiffLineType.REMOVED }
        assertEquals(2, removed.oldLineNumber)
        assertNull(removed.newLineNumber)

        val added = result.lines.filter { it.type == DiffLineType.ADDED }
        assertEquals(2, added[0].newLineNumber)
        assertEquals(3, added[1].newLineNumber)
    }

    @Test
    fun `parses multiple files`() {
        val raw = """
            diff --git a/one.kt b/one.kt
            --- a/one.kt
            +++ b/one.kt
            @@ -1 +1 @@
            -old
            +new
            diff --git a/two.kt b/two.kt
            --- a/two.kt
            +++ b/two.kt
            @@ -1 +1,2 @@
             same
            +added
        """.trimIndent()

        val result = DiffParser.parse(raw)

        assertEquals(2, result.files.size)
        assertEquals("one.kt", result.files[0].displayPath)
        assertEquals("two.kt", result.files[1].displayPath)
        assertEquals(2, result.additions)
        assertEquals(1, result.deletions)
    }

    @Test
    fun `recognises new files`() {
        val raw = """
            diff --git a/new.kt b/new.kt
            new file mode 100644
            --- /dev/null
            +++ b/new.kt
            @@ -0,0 +1,2 @@
            +class NewFile
            +
        """.trimIndent()

        val file = DiffParser.parse(raw).files.single()

        assertTrue(file.isNew)
        assertFalse(file.isDeleted)
        assertEquals("new.kt", file.displayPath)
        assertEquals(2, file.additions)
        assertEquals(0, file.deletions)
    }

    @Test
    fun `recognises deleted files`() {
        val raw = """
            diff --git a/legacy.kt b/legacy.kt
            deleted file mode 100644
            index aaaaaaa..0000000
            --- a/legacy.kt
            +++ /dev/null
            @@ -1,2 +0,0 @@
            -fun deprecated() {}
            -val unused = 1
        """.trimIndent()

        val file = DiffParser.parse(raw).files.single()

        assertTrue(file.isDeleted)
        assertFalse(file.isNew)
        assertEquals("legacy.kt", file.displayPath)
        assertEquals(0, file.additions)
        assertEquals(2, file.deletions)
        assertEquals("legacy.kt:1:0", file.hunks.single().id)
    }

    @Test
    fun `parses multiple hunks in a single file`() {
        val raw = """
            diff --git a/Main.kt b/Main.kt
            --- a/Main.kt
            +++ b/Main.kt
            @@ -1,3 +1,3 @@
             package demo
            -val v = 1
            +val v = 2
             
            @@ -20,3 +20,4 @@ fun compute()
             fun compute() {
            +    log("start")
                 return
             }
        """.trimIndent()

        val file = DiffParser.parse(raw).files.single()

        assertEquals(2, file.hunks.size)
        assertEquals("Main.kt:1:1", file.hunks[0].id)
        assertEquals("Main.kt:20:20", file.hunks[1].id)
        assertEquals(1, file.hunks[0].additions)
        assertEquals(1, file.hunks[0].deletions)
        assertEquals(1, file.hunks[1].additions)
        assertEquals(0, file.hunks[1].deletions)
        assertEquals(2, file.additions)
        assertEquals(1, file.deletions)
    }

    @Test
    fun `preserves empty context line inside hunk without phantom trailing line`() {
        val raw = "diff --git a/note.txt b/note.txt\n" +
            "--- a/note.txt\n" +
            "+++ b/note.txt\n" +
            "@@ -1,4 +1,4 @@\n" +
            " line1\n" +
            "\n" +
            "-old\n" +
            "+new\n" +
            " line4\n"

        val hunk = DiffParser.parse(raw).files.single().hunks.single()

        assertEquals(5, hunk.lines.size)
        assertEquals(DiffLineType.CONTEXT, hunk.lines[1].type)
        assertEquals("", hunk.lines[1].content)
        assertEquals(2, hunk.lines[1].oldLineNumber)
        assertEquals(2, hunk.lines[1].newLineNumber)
        assertEquals(4, hunk.lines[4].oldLineNumber)
        assertEquals(4, hunk.lines[4].newLineNumber)
    }

    @Test
    fun `handles file paths containing spaces`() {
        val raw = """
            diff --git a/my folder/hello world.kt b/my folder/hello world.kt
            index 1234567..89abcde 100644
            --- a/my folder/hello world.kt
            +++ b/my folder/hello world.kt
            @@ -1,2 +1,2 @@
            -val x = "a"
            +val x = "b"
             val y = 2
        """.trimIndent()

        val file = DiffParser.parse(raw).files.single()

        assertEquals("my folder/hello world.kt", file.displayPath)
        assertEquals(1, file.additions)
        assertEquals(1, file.deletions)
    }

    @Test
    fun `parses synthetic new file diff generated without git history`() {
        val raw = "diff --git a/src/hello.kt b/src/hello.kt\n" +
            "new file mode 100644\n" +
            "--- /dev/null\n" +
            "+++ b/src/hello.kt\n" +
            "@@ -0,0 +1,2 @@\n" +
            "+fun hello() = \"hi\"\n" +
            "+fun main() = println(hello())\n"

        val result = DiffParser.parse(raw)
        val file = result.files.single()
        val hunk = file.hunks.single()

        assertTrue(file.isNew)
        assertEquals("src/hello.kt", file.displayPath)
        assertEquals(2, hunk.lines.size)
        assertEquals(1, hunk.lines[0].newLineNumber)
        assertEquals(2, hunk.lines[1].newLineNumber)
    }

    @Test
    fun `does not advance line numbers on no newline marker`() {
        val raw = """
            diff --git a/eof.txt b/eof.txt
            --- a/eof.txt
            +++ b/eof.txt
            @@ -1,2 +1,2 @@
             first
            -second
            \ No newline at end of file
            +second_updated
            \ No newline at end of file
        """.trimIndent()

        val hunk = DiffParser.parse(raw).files.single().hunks.single()
        val markers = hunk.lines.filter { it.content.startsWith("\\ ") }

        assertEquals(2, markers.size)
        assertNull(markers[0].oldLineNumber)
        assertNull(markers[0].newLineNumber)
        assertNull(markers[1].oldLineNumber)
        assertNull(markers[1].newLineNumber)

        val added = hunk.lines.single { it.type == DiffLineType.ADDED }
        assertEquals(2, added.newLineNumber)
    }

    @Test
    fun `empty diff returns empty result`() {
        val result = DiffParser.parse("")

        assertTrue(result.files.isEmpty())
        assertTrue(result.lines.isEmpty())
        assertEquals(0, result.additions)
        assertEquals(0, result.deletions)
    }

    @Test
    fun `creates stable hunk ids`() {
        val raw = """
            diff --git a/app.kt b/app.kt
            --- a/app.kt
            +++ b/app.kt
            @@ -10,2 +10,2 @@
            -old
            +new
        """.trimIndent()

        val first = DiffParser.parse(raw).files.single().hunks.single()
        val second = DiffParser.parse(raw).files.single().hunks.single()

        assertEquals(first.id, second.id)
    }
}
