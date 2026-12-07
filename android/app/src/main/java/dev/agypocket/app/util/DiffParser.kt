package dev.agypocket.app.util

enum class DiffLineType {
    FILE_HEADER,
    HUNK_HEADER,
    ADDED,
    REMOVED,
    CONTEXT
}

data class DiffLine(
    val type: DiffLineType,
    val oldLineNumber: Int? = null,
    val newLineNumber: Int? = null,
    val content: String
)

data class DiffSummary(
    val lines: List<DiffLine>,
    val additions: Int,
    val deletions: Int
)

object DiffParser {
    private val hunkRegex = Regex("""^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@.*""")

    fun parse(unifiedDiff: String): DiffSummary {
        if (unifiedDiff.isBlank()) {
            return DiffSummary(emptyList(), 0, 0)
        }

        val result = mutableListOf<DiffLine>()
        var oldLine = 0
        var newLine = 0
        var additions = 0
        var deletions = 0

        for (rawLine in unifiedDiff.lines()) {
            when {
                rawLine.startsWith("diff --git") ||
                    rawLine.startsWith("index ") ||
                    rawLine.startsWith("--- ") ||
                    rawLine.startsWith("+++ ") ||
                    rawLine.startsWith("new file mode") ||
                    rawLine.startsWith("deleted file mode") -> {
                    result.add(DiffLine(DiffLineType.FILE_HEADER, content = rawLine))
                }

                rawLine.startsWith("@@") -> {
                    val match = hunkRegex.find(rawLine)
                    if (match != null) {
                        oldLine = match.groupValues[1].toIntOrNull() ?: 1
                        newLine = match.groupValues[2].toIntOrNull() ?: 1
                    }
                    result.add(DiffLine(DiffLineType.HUNK_HEADER, content = rawLine))
                }

                rawLine.startsWith("+") -> {
                    additions++
                    result.add(
                        DiffLine(
                            type = DiffLineType.ADDED,
                            oldLineNumber = null,
                            newLineNumber = newLine++,
                            content = rawLine
                        )
                    )
                }

                rawLine.startsWith("-") -> {
                    deletions++
                    result.add(
                        DiffLine(
                            type = DiffLineType.REMOVED,
                            oldLineNumber = oldLine++,
                            newLineNumber = null,
                            content = rawLine
                        )
                    )
                }

                else -> {
                    val o = if (oldLine > 0) oldLine++ else null
                    val n = if (newLine > 0) newLine++ else null
                    result.add(
                        DiffLine(
                            type = DiffLineType.CONTEXT,
                            oldLineNumber = o,
                            newLineNumber = n,
                            content = rawLine
                        )
                    )
                }
            }
        }

        return DiffSummary(result, additions, deletions)
    }
}
