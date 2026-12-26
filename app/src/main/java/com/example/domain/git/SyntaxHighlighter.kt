package com.example.domain.git

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.example.ui.theme.SyntaxColors

enum class CodeLanguage(val label: String) {
    KOTLIN("Kotlin"),
    JAVA("Java"),
    PYTHON("Python"),
    JAVASCRIPT("JS/TS"),
    JSON("JSON"),
    XML("XML/HTML"),
    MARKDOWN("Markdown"),
    YAML("YAML"),
    SHELL("Shell"),
    C_CPP("C/C++"),
    RUST("Rust"),
    GO("Go"),
    PLAIN("Text"),
}

/**
 * Zero-dependency pure-Kotlin syntax highlighter calibrated for PocketGit's Light/Dark calm code surfaces.
 */
object SyntaxHighlighter {

    fun detectLanguage(filePath: String): CodeLanguage {
        val name = filePath.substringAfterLast('/').lowercase()
        val ext = name.substringAfterLast('.', "")
        return when {
            ext in listOf("kt", "kts") -> CodeLanguage.KOTLIN
            ext in listOf("java", "groovy", "gradle") -> CodeLanguage.JAVA
            ext == "py" -> CodeLanguage.PYTHON
            ext in listOf("js", "jsx", "ts", "tsx", "mjs") -> CodeLanguage.JAVASCRIPT
            ext == "json" -> CodeLanguage.JSON
            ext in listOf("xml", "html", "htm", "svg") -> CodeLanguage.XML
            ext in listOf("md", "markdown") -> CodeLanguage.MARKDOWN
            ext in listOf("yml", "yaml", "toml", "properties") -> CodeLanguage.YAML
            ext in listOf("sh", "bash", "zsh") || name == "dockerfile" || name == "makefile" -> CodeLanguage.SHELL
            ext in listOf("c", "h", "cpp", "hpp", "cc") -> CodeLanguage.C_CPP
            ext == "rs" -> CodeLanguage.RUST
            ext == "go" -> CodeLanguage.GO
            else -> CodeLanguage.PLAIN
        }
    }

    private val commonKeywords = mapOf(
        CodeLanguage.KOTLIN to setOf(
            "package", "import", "class", "interface", "object", "fun", "val", "var", "data",
            "sealed", "enum", "override", "open", "abstract", "private", "protected", "public",
            "internal", "suspend", "inline", "return", "if", "else", "when", "for", "while",
            "do", "try", "catch", "finally", "throw", "null", "true", "false", "is", "as", "in",
            "companion", "const", "lateinit", "by", "this", "super", "typealias", "operator",
        ),
        CodeLanguage.JAVA to setOf(
            "package", "import", "class", "interface", "enum", "extends", "implements", "public",
            "private", "protected", "static", "final", "void", "new", "return", "if", "else",
            "switch", "case", "for", "while", "try", "catch", "finally", "throw", "throws",
            "null", "true", "false", "this", "super", "int", "long", "boolean", "double", "float",
            "def", "plugins", "dependencies", "android",
        ),
        CodeLanguage.PYTHON to setOf(
            "def", "class", "import", "from", "as", "return", "if", "elif", "else", "for",
            "while", "try", "except", "finally", "with", "yield", "lambda", "pass", "break",
            "continue", "and", "or", "not", "in", "is", "None", "True", "False", "async", "await",
        ),
        CodeLanguage.JAVASCRIPT to setOf(
            "import", "export", "from", "default", "const", "let", "var", "function", "return",
            "if", "else", "switch", "case", "for", "while", "try", "catch", "finally", "throw",
            "new", "class", "extends", "async", "await", "null", "undefined", "true", "false",
            "interface", "type", "enum", "implements", "typeof", "of", "in",
        ),
        CodeLanguage.RUST to setOf(
            "fn", "let", "mut", "pub", "struct", "enum", "impl", "trait", "use", "mod", "match",
            "if", "else", "for", "while", "loop", "return", "async", "await", "where", "const",
            "true", "false", "self", "Self", "Some", "None", "Ok", "Err",
        ),
        CodeLanguage.GO to setOf(
            "package", "import", "func", "var", "const", "type", "struct", "interface", "map",
            "chan", "go", "defer", "return", "if", "else", "switch", "case", "for", "range",
            "select", "nil", "true", "false",
        ),
        CodeLanguage.C_CPP to setOf(
            "include", "define", "int", "char", "float", "double", "void", "bool", "const",
            "static", "struct", "class", "public", "private", "namespace", "template", "auto",
            "return", "if", "else", "switch", "case", "for", "while", "nullptr", "NULL", "true", "false",
        ),
        CodeLanguage.SHELL to setOf(
            "if", "then", "else", "elif", "fi", "for", "in", "do", "done", "while", "case",
            "esac", "export", "local", "echo", "exit", "set", "function", "return", "true", "false",
        ),
    )

    private val stringDouble = Regex("\"(?:\\\\.|[^\"\\\\])*\"")
    private val stringSingle = Regex("'(?:\\\\.|[^'\\\\])*'")
    private val numberRegex = Regex("\\b\\d+(?:\\.\\d+)?[fFLuU]?\\b")
    private val annotationRegex = Regex("@[A-Za-z_][A-Za-z0-9_]*")
    private val xmlTagRegex = Regex("</?[A-Za-z_][A-Za-z0-9_.:-]*|/?>")
    private val wordRegex = Regex("\\b[A-Za-z_][A-Za-z0-9_]*\\b")
    private val jsonKeyRegex = Regex("\"[^\"]+\"(?=\\s*:)")

    fun highlightLine(line: String, language: CodeLanguage, colors: SyntaxColors): AnnotatedString {
        if (line.isEmpty() || language == CodeLanguage.PLAIN || line.length > 1200) {
            return AnnotatedString(line)
        }
        return buildAnnotatedString {
            append(line)
            when (language) {
                CodeLanguage.MARKDOWN -> highlightMarkdown(line, colors)
                CodeLanguage.XML -> highlightXml(line, colors)
                CodeLanguage.JSON -> highlightJson(line, colors)
                CodeLanguage.YAML -> highlightYaml(line, colors)
                else -> highlightCodeLine(line, language, colors)
            }
        }
    }

    fun highlightDocument(text: String, language: CodeLanguage, colors: SyntaxColors): AnnotatedString {
        if (text.isEmpty() || language == CodeLanguage.PLAIN) {
            return AnnotatedString(text)
        }
        val lines = text.split('\n')
        return buildAnnotatedString {
            lines.forEachIndexed { idx, line ->
                append(highlightLine(line, language, colors))
                if (idx < lines.lastIndex) append('\n')
            }
        }
    }

    private fun AnnotatedString.Builder.highlightCodeLine(
        line: String,
        language: CodeLanguage,
        colors: SyntaxColors,
    ) {
        val commentToken = if (language == CodeLanguage.PYTHON || language == CodeLanguage.SHELL) "#" else "//"
        val commentIdx = findUnquotedComment(line, commentToken)
        val codePart = if (commentIdx >= 0) line.substring(0, commentIdx) else line

        val keywords = commonKeywords[language].orEmpty()

        // Words: keywords & capitalized Types
        for (match in wordRegex.findAll(codePart)) {
            val w = match.value
            val start = match.range.first
            val end = match.range.last + 1
            when {
                w in keywords -> addStyle(
                    SpanStyle(color = colors.keyword, fontWeight = FontWeight.Medium),
                    start,
                    end,
                )
                w.first().isUpperCase() && w.length > 1 -> addStyle(
                    SpanStyle(color = colors.type),
                    start,
                    end,
                )
                end < codePart.length && codePart[end] == '(' -> addStyle(
                    SpanStyle(color = colors.functionName),
                    start,
                    end,
                )
            }
        }

        // Numbers
        for (m in numberRegex.findAll(codePart)) {
            addStyle(SpanStyle(color = colors.number), m.range.first, m.range.last + 1)
        }

        // Annotations / decorators
        for (m in annotationRegex.findAll(codePart)) {
            addStyle(SpanStyle(color = colors.annotation), m.range.first, m.range.last + 1)
        }

        // Strings (applied last so string color overrides inner keywords/numbers)
        for (m in stringDouble.findAll(codePart)) {
            addStyle(SpanStyle(color = colors.string), m.range.first, m.range.last + 1)
        }
        for (m in stringSingle.findAll(codePart)) {
            addStyle(SpanStyle(color = colors.string), m.range.first, m.range.last + 1)
        }

        // Line comments
        if (commentIdx >= 0) {
            addStyle(
                SpanStyle(color = colors.comment, fontStyle = FontStyle.Italic),
                commentIdx,
                line.length,
            )
        }
    }

    private fun AnnotatedString.Builder.highlightJson(line: String, colors: SyntaxColors) {
        for (m in stringDouble.findAll(line)) {
            addStyle(SpanStyle(color = colors.string), m.range.first, m.range.last + 1)
        }
        for (m in jsonKeyRegex.findAll(line)) {
            addStyle(SpanStyle(color = colors.keyword), m.range.first, m.range.last + 1)
        }
        for (m in numberRegex.findAll(line)) {
            addStyle(SpanStyle(color = colors.number), m.range.first, m.range.last + 1)
        }
        for (m in Regex("\\b(true|false|null)\\b").findAll(line)) {
            addStyle(SpanStyle(color = colors.annotation, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
        }
    }

    private fun AnnotatedString.Builder.highlightXml(line: String, colors: SyntaxColors) {
        val trim = line.trimStart()
        if (trim.startsWith("<!--")) {
            addStyle(SpanStyle(color = colors.comment, fontStyle = FontStyle.Italic), 0, line.length)
            return
        }
        for (m in xmlTagRegex.findAll(line)) {
            addStyle(SpanStyle(color = colors.tag, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
        }
        for (m in Regex("[A-Za-z_:][A-Za-z0-9_.:-]*(?=\\s*=)").findAll(line)) {
            addStyle(SpanStyle(color = colors.annotation), m.range.first, m.range.last + 1)
        }
        for (m in stringDouble.findAll(line)) {
            addStyle(SpanStyle(color = colors.string), m.range.first, m.range.last + 1)
        }
    }

    private fun AnnotatedString.Builder.highlightMarkdown(line: String, colors: SyntaxColors) {
        val trimmed = line.trimStart()
        when {
            trimmed.startsWith("#") -> addStyle(
                SpanStyle(color = colors.keyword, fontWeight = FontWeight.Bold),
                0,
                line.length,
            )
            trimmed.startsWith(">") -> addStyle(
                SpanStyle(color = colors.comment, fontStyle = FontStyle.Italic),
                0,
                line.length,
            )
            else -> {
                for (m in Regex("`[^`]+`").findAll(line)) {
                    addStyle(SpanStyle(color = colors.string), m.range.first, m.range.last + 1)
                }
                for (m in Regex("\\*\\*[^*]+\\*\\*").findAll(line)) {
                    addStyle(SpanStyle(fontWeight = FontWeight.Bold), m.range.first, m.range.last + 1)
                }
            }
        }
    }

    private fun AnnotatedString.Builder.highlightYaml(line: String, colors: SyntaxColors) {
        val commentIdx = findUnquotedComment(line, "#")
        val codePart = if (commentIdx >= 0) line.substring(0, commentIdx) else line
        val colonIdx = codePart.indexOf(':')
        if (colonIdx > 0) {
            addStyle(SpanStyle(color = colors.keyword), 0, colonIdx)
        }
        for (m in stringDouble.findAll(codePart)) {
            addStyle(SpanStyle(color = colors.string), m.range.first, m.range.last + 1)
        }
        for (m in numberRegex.findAll(codePart)) {
            addStyle(SpanStyle(color = colors.number), m.range.first, m.range.last + 1)
        }
        if (commentIdx >= 0) {
            addStyle(SpanStyle(color = colors.comment, fontStyle = FontStyle.Italic), commentIdx, line.length)
        }
    }

    private fun findUnquotedComment(line: String, marker: String): Int {
        var inDouble = false
        var inSingle = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (c == '\\' && (inDouble || inSingle)) {
                i += 2
                continue
            }
            if (c == '"' && !inSingle) inDouble = !inDouble
            else if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (!inDouble && !inSingle && line.startsWith(marker, i)) return i
            i++
        }
        return -1
    }
}
