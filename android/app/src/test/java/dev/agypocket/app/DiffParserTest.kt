package dev.agypocket.app

import dev.agypocket.app.util.DiffLineType
import dev.agypocket.app.util.DiffParser
import org.junit.Assert.assertEquals
import org.junit.Test

class DiffParserTest {

    @Test
    fun parsesUnifiedGitDiffWithLineNumbers() {
        val raw = """
            diff --git a/src/main.rs b/src/main.rs
            index 1111111..2222222 100644
            --- a/src/main.rs
            +++ b/src/main.rs
            @@ -1,3 +1,4 @@
             fn main() {
            -    println!("old");
            +    println!("new");
            +    println!("extra");
             }
        """.trimIndent()

        val summary = DiffParser.parse(raw)
        assertEquals(2, summary.additions)
        assertEquals(1, summary.deletions)

        val removed = summary.lines.first { it.type == DiffLineType.REMOVED }
        assertEquals(2, removed.oldLineNumber)
        assertEquals(null, removed.newLineNumber)

        val added = summary.lines.filter { it.type == DiffLineType.ADDED }
        assertEquals(2, added[0].newLineNumber)
        assertEquals(3, added[1].newLineNumber)
    }
}
