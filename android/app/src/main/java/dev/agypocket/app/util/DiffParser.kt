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

data class DiffHunk(
    val id: String,
    val header: String,
    val oldStart: Int,
    val newStart: Int,
    val lines: List<DiffLine>
) {
    val additions: Int
        get() = lines.count { it.type == DiffLineType.ADDED }

    val deletions: Int
        get() = lines.count { it.type == DiffLineType.REMOVED }
}

data class DiffFile(
    val oldPath: String,
    val newPath: String,
    val hunks: List<DiffHunk>,
    val isNew: Boolean = false,
    val isDeleted: Boolean = false
) {
    val displayPath: String
        get() = when {
            newPath.isNotBlank() && newPath != "/dev/null" -> newPath.removePrefix("b/")
            else -> oldPath.removePrefix("a/")
        }

    val stableKey: String
        get() = "$oldPath->$newPath"

    val additions: Int
        get() = hunks.sumOf { it.additions }

    val deletions: Int
        get() = hunks.sumOf { it.deletions }
}

data class DiffSummary(
    val lines: List<DiffLine>,
    val additions: Int,
    val deletions: Int,
    val files: List<DiffFile> = emptyList()
)

object DiffParser {
    private val hunkRegex = Regex("""^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@.*""")
    private val quotedFileRegex = Regex("""^diff --git "a/(.+)" "b/(.+)"$""")
    private val plainFileRegex = Regex("""^diff --git a/(.+) b/(.+)$""")

    private fun cleanHeaderPath(raw: String): String {
        val withoutTimestamp = raw.substringBefore('\t').trim()
        return if (withoutTimestamp.length >= 2 &&
            withoutTimestamp.startsWith('"') &&
            withoutTimestamp.endsWith('"')
        ) {
            withoutTimestamp.substring(1, withoutTimestamp.length - 1)
        } else {
            withoutTimestamp
        }
    }

    private fun computeDisplayKey(oldPath: String, newPath: String): String = when {
        newPath.isNotBlank() && newPath != "/dev/null" -> newPath.removePrefix("b/")
        else -> oldPath.removePrefix("a/")
    }

    fun parse(unifiedDiff: String): DiffSummary {
        if (unifiedDiff.isBlank()) {
            return DiffSummary(
                lines = emptyList(),
                additions = 0,
                deletions = 0,
                files = emptyList()
            )
        }

        val normalized = unifiedDiff.replace("\r\n", "\n").removeSuffix("\n")
        val flatLines = mutableListOf<DiffLine>()
        val parsedFiles = mutableListOf<DiffFile>()

        var oldLine = 0
        var newLine = 0
        var additions = 0
        var deletions = 0

        var currentOldPath = ""
        var currentNewPath = ""
        var currentFileIsNew = false
        var currentFileIsDeleted = false
        var currentHunks = mutableListOf<DiffHunk>()

        var currentHunkHeader: String? = null
        var currentHunkOldStart = 0
        var currentHunkNewStart = 0
        var currentHunkLines = mutableListOf<DiffLine>()

        fun flushHunk() {
            val header = currentHunkHeader ?: return
            val fileKey = computeDisplayKey(currentOldPath, currentNewPath)
            val baseId = "$fileKey:$currentHunkOldStart:$currentHunkNewStart"
            val duplicateCount = currentHunks.count { it.id == baseId || it.id.startsWith("$baseId#") }
            val uniqueId = if (duplicateCount == 0) baseId else "$baseId#$duplicateCount"

            currentHunks += DiffHunk(
                id = uniqueId,
                header = header,
                oldStart = currentHunkOldStart,
                newStart = currentHunkNewStart,
                lines = currentHunkLines.toList()
            )

            currentHunkHeader = null
            currentHunkLines = mutableListOf()
        }

        fun flushFile() {
            if (currentOldPath.isBlank() && currentNewPath.isBlank()) return

            flushHunk()

            parsedFiles += DiffFile(
                oldPath = currentOldPath,
                newPath = currentNewPath,
                hunks = currentHunks.toList(),
                isNew = currentFileIsNew || currentOldPath == "/dev/null",
                isDeleted = currentFileIsDeleted || currentNewPath == "/dev/null"
            )

            currentOldPath = ""
            currentNewPath = ""
            currentHunks = mutableListOf()
            currentFileIsNew = false
            currentFileIsDeleted = false
            oldLine = 0
            newLine = 0
        }

        for (rawLine in normalized.lines()) {
            val fileMatch = quotedFileRegex.matchEntire(rawLine) ?: plainFileRegex.matchEntire(rawLine)
            if (fileMatch != null) {
                flushFile()
                currentOldPath = "a/${fileMatch.groupValues[1]}"
                currentNewPath = "b/${fileMatch.groupValues[2]}"
                flatLines += DiffLine(DiffLineType.FILE_HEADER, content = rawLine)
                continue
            }

            when {
                rawLine.startsWith("new file mode") -> {
                    currentFileIsNew = true
                    flatLines += DiffLine(DiffLineType.FILE_HEADER, content = rawLine)
                }

                rawLine.startsWith("deleted file mode") -> {
                    currentFileIsDeleted = true
                    flatLines += DiffLine(DiffLineType.FILE_HEADER, content = rawLine)
                }

                rawLine.startsWith("--- ") && currentHunkHeader == null -> {
                    if (currentHunks.isNotEmpty()) {
                        flushFile()
                    }
                    currentOldPath = cleanHeaderPath(rawLine.removePrefix("--- "))
                    if (currentOldPath == "/dev/null") {
                        currentFileIsNew = true
                    }
                    flatLines += DiffLine(DiffLineType.FILE_HEADER, content = rawLine)
                }

                rawLine.startsWith("+++ ") && currentHunkHeader == null -> {
                    currentNewPath = cleanHeaderPath(rawLine.removePrefix("+++ "))
                    if (currentNewPath == "/dev/null") {
                        currentFileIsDeleted = true
                    }
                    flatLines += DiffLine(DiffLineType.FILE_HEADER, content = rawLine)
                }

                currentHunkHeader == null && (
                    rawLine.startsWith("index ") ||
                        rawLine.startsWith("old mode ") ||
                        rawLine.startsWith("new mode ") ||
                        rawLine.startsWith("similarity index ") ||
                        rawLine.startsWith("dissimilarity index ") ||
                        rawLine.startsWith("rename from ") ||
                        rawLine.startsWith("rename to ") ||
                        rawLine.startsWith("copy from ") ||
                        rawLine.startsWith("copy to ") ||
                        rawLine.startsWith("Binary files ")
                    ) -> {
                    flatLines += DiffLine(DiffLineType.FILE_HEADER, content = rawLine)
                }

                rawLine.startsWith("@@") -> {
                    flushHunk()
                    val match = hunkRegex.find(rawLine)
                    oldLine = match?.groupValues?.get(1)?.toIntOrNull() ?: 1
                    newLine = match?.groupValues?.get(2)?.toIntOrNull() ?: 1

                    currentHunkHeader = rawLine
                    currentHunkOldStart = oldLine
                    currentHunkNewStart = newLine

                    flatLines += DiffLine(DiffLineType.HUNK_HEADER, content = rawLine)
                }

                rawLine.startsWith("+") && currentHunkHeader != null -> {
                    additions++
                    val line = DiffLine(
                        type = DiffLineType.ADDED,
                        oldLineNumber = null,
                        newLineNumber = newLine++,
                        content = rawLine
                    )
                    flatLines += line
                    currentHunkLines += line
                }

                rawLine.startsWith("-") && currentHunkHeader != null -> {
                    deletions++
                    val line = DiffLine(
                        type = DiffLineType.REMOVED,
                        oldLineNumber = oldLine++,
                        newLineNumber = null,
                        content = rawLine
                    )
                    flatLines += line
                    currentHunkLines += line
                }

                rawLine.startsWith("\\ ") && currentHunkHeader != null -> {
                    // Metadata line like "\ No newline at end of file" must not advance line counters
                    val line = DiffLine(
                        type = DiffLineType.CONTEXT,
                        oldLineNumber = null,
                        newLineNumber = null,
                        content = rawLine
                    )
                    flatLines += line
                    currentHunkLines += line
                }

                currentHunkHeader != null -> {
                    val contextOldLine = if (oldLine > 0) oldLine++ else null
                    val contextNewLine = if (newLine > 0) newLine++ else null
                    val line = DiffLine(
                        type = DiffLineType.CONTEXT,
                        oldLineNumber = contextOldLine,
                        newLineNumber = contextNewLine,
                        content = rawLine
                    )
                    flatLines += line
                    currentHunkLines += line
                }

                else -> {
                    flatLines += DiffLine(DiffLineType.FILE_HEADER, content = rawLine)
                }
            }
        }

        flushFile()

        return DiffSummary(
            lines = flatLines,
            additions = additions,
            deletions = deletions,
            files = parsedFiles
        )
    }
}
