package com.pocketide.core.editor

/** Where a suggestion came from — used for ordering and for the popup's detail text. */
enum class SuggestionKind { SCOPE, KEYWORD, SNIPPET, WORD, BRACKET }

data class Suggestion(
    val label: String,
    val insertText: String,
    val detail: String,
    val kind: SuggestionKind,
    val prefixLength: Int,
    val isSnippet: Boolean = false,
)

/** A snippet template using `$1` / `${1:placeholder}` tab stops (Sora snippet syntax). */
data class SnippetTemplate(val label: String, val detail: String, val template: String)

/**
 * Offline, dependency-free completion engine.
 *
 * It is deliberately a *pure* Kotlin object: no Android or Sora types. The Sora adapter
 * ([PocketLanguage]) only translates its output into Sora completion items, which keeps the
 * ranking rules unit-testable and fast enough to run on low-memory devices.
 *
 * Suggestion sources, in ranking order:
 * 1. identifiers declared in the enclosing brace scope (structural, brace-aware),
 * 2. language keywords,
 * 3. code snippets,
 * 4. identifiers found elsewhere in the document (frequency-ranked),
 * 5. closing brackets for an already-typed opening bracket.
 */
object CompletionEngine {

    private const val MAX_SNAPSHOT_CHARS = 200_000
    private val identifierRegex = Regex("[A-Za-z_][A-Za-z0-9_]*")

    fun offsetOf(text: String, line: Int, column: Int): Int {
        if (line <= 0) return column.coerceIn(0, text.length)
        var currentLine = 0
        var index = 0
        while (index < text.length && currentLine < line) {
            if (text[index] == '\n') currentLine++
            index++
        }
        if (currentLine < line) return text.length
        return (index + column).coerceIn(0, text.length)
    }

    /** Identifier prefix immediately before [offset]. */
    fun prefixAt(text: String, offset: Int): String {
        var start = offset.coerceIn(0, text.length)
        while (start > 0 && isIdentifierPart(text[start - 1])) start--
        return text.substring(start, offset.coerceIn(0, text.length))
    }

    fun closingPairFor(char: Char): Char? = when (char) {
        '(' -> ')'
        '[' -> ']'
        '{' -> '}'
        '"' -> '"'
        '\'' -> '\''
        '`' -> '`'
        else -> null
    }

    fun suggestions(
        text: String,
        line: Int,
        column: Int,
        languageId: String,
        limit: Int = 60,
    ): List<Suggestion> {
        if (text.length > MAX_SNAPSHOT_CHARS) return emptyList()
        val offset = offsetOf(text, line, column)
        val prefix = prefixAt(text, offset)

        if (prefix.isEmpty()) {
            val before = if (offset in 1..text.length) text[offset - 1] else null
            val closing = before?.let { closingPairFor(it) } ?: return emptyList()
            return listOf(
                Suggestion(
                    label = closing.toString(),
                    insertText = closing.toString(),
                    detail = "close ${describe(before!!)}",
                    kind = SuggestionKind.BRACKET,
                    prefixLength = 0,
                ),
            )
        }

        val results = LinkedHashMap<String, Suggestion>()
        fun offer(suggestion: Suggestion) {
            val existing = results[suggestion.label]
            if (existing == null || rank(suggestion.kind) < rank(existing.kind)) {
                results[suggestion.label] = suggestion
            }
        }

        scopeIdentifiers(text, offset)
            .asSequence()
            .filter { matches(it, prefix) && it != prefix }
            .take(20)
            .forEach { offer(word(it, prefix, "in scope", SuggestionKind.SCOPE)) }

        keywordsFor(languageId)
            .asSequence()
            .filter { matches(it, prefix) }
            .forEach { offer(word(it, prefix, "keyword", SuggestionKind.KEYWORD)) }

        snippetsFor(languageId)
            .asSequence()
            .filter { matches(it.label, prefix) }
            .forEach { snippet ->
                offer(
                    Suggestion(
                        label = snippet.label,
                        insertText = snippet.template,
                        detail = snippet.detail,
                        kind = SuggestionKind.SNIPPET,
                        prefixLength = prefix.length,
                        isSnippet = true,
                    ),
                )
            }

        documentWords(text)
            .entries
            .asSequence()
            .filter { matches(it.key, prefix) && it.key != prefix }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.length })
            .take(limit)
            .forEach { offer(word(it.key, prefix, "word", SuggestionKind.WORD)) }

        return results.values
            .sortedWith(compareBy<Suggestion> { rank(it.kind) }.thenBy { it.label.length }.thenBy { it.label })
            .take(limit)
    }

    fun keywordsFor(languageId: String): List<String> = keywords[languageId].orEmpty()

    fun snippetsFor(languageId: String): List<SnippetTemplate> = snippets[languageId].orEmpty()

    /** All identifiers of the document with their occurrence counts. */
    fun documentWords(text: String): Map<String, Int> {
        val counts = LinkedHashMap<String, Int>()
        identifierRegex.findAll(text).forEach { match ->
            val value = match.value
            if (value.length >= 2 && value !in keywordsAll) {
                counts[value] = (counts[value] ?: 0) + 1
            }
        }
        return counts
    }

    /**
     * Identifiers declared inside the innermost enclosing `{}` block before [offset].
     * This is the offline "structural" suggestion source: it prefers names that are actually
     * in scope instead of suggesting the whole document alphabetically.
     */
    fun scopeIdentifiers(text: String, offset: Int): Set<String> {
        val safeOffset = offset.coerceIn(0, text.length)
        var depth = 0
        var index = safeOffset - 1
        var scopeStart = 0
        while (index >= 0) {
            when (text[index]) {
                '}' -> depth++
                '{' -> if (depth == 0) {
                    scopeStart = index + 1
                    index = -1
                    continue
                } else {
                    depth--
                }
            }
            index--
        }
        val scopeText = text.substring(scopeStart, safeOffset)
        val identifiers = LinkedHashSet<String>()
        identifierRegex.findAll(scopeText).forEach { identifiers += it.value }
        return identifiers
    }

    private fun word(value: String, prefix: String, detail: String, kind: SuggestionKind) = Suggestion(
        label = value,
        insertText = value,
        detail = detail,
        kind = kind,
        prefixLength = prefix.length,
    )

    /** Case-insensitive prefix match plus a camelCase abbreviation match (`gN` → `getNodeCount`). */
    private fun matches(candidate: String, prefix: String): Boolean {
        if (candidate.length < prefix.length) return false
        if (candidate.startsWith(prefix, ignoreCase = true)) return true
        if (prefix.length < 2) return false
        if (camelInitials(candidate).startsWith(prefix.lowercase())) return true
        return candidate.contains(prefix, ignoreCase = true) && prefix.length >= 3
    }

    /** `getNodeCount` → `gnc`, so `gN` and `gnc` both match. */
    private fun camelInitials(candidate: String): String = buildString {
        candidate.forEachIndexed { index, char ->
            if (index == 0 || char.isUpperCase() || char == '_') append(char.lowercaseChar())
        }
    }

    private fun isIdentifierPart(char: Char): Boolean =
        char.isLetterOrDigit() || char == '_' || char == '$'

    private fun describe(char: Char): String = when (char) {
        '(' -> "parenthesis"
        '[' -> "bracket"
        '{' -> "brace"
        else -> "quote"
    }

    private fun rank(kind: SuggestionKind): Int = when (kind) {
        SuggestionKind.SCOPE -> 0
        SuggestionKind.KEYWORD -> 1
        SuggestionKind.SNIPPET -> 2
        SuggestionKind.WORD -> 3
        SuggestionKind.BRACKET -> 4
    }

    private val keywords: Map<String, List<String>> = mapOf(
        "kotlin" to listOf(
            "abstract", "actual", "annotation", "as", "break", "by", "catch", "class", "companion",
            "const", "constructor", "continue", "data", "delegate", "do", "else", "enum", "expect",
            "external", "false", "field", "file", "final", "finally", "for", "fun", "get", "if", "import",
            "in", "init", "inline", "inner", "interface", "internal", "is", "lateinit", "object", "open",
            "operator", "out", "override", "package", "param", "private", "property", "protected", "public",
            "receiver", "return", "sealed", "set", "super", "suspend", "tailrec", "this", "throw", "true",
            "try", "typealias", "val", "var", "vararg", "when", "where", "while",
        ),
        "java" to listOf(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float",
            "for", "if", "implements", "import", "instanceof", "int", "interface", "long", "native", "new",
            "package", "private", "protected", "public", "return", "short", "static", "strictfp", "super",
            "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void", "volatile", "while",
        ),
        "javascript" to listOf(
            "async", "await", "break", "case", "catch", "class", "const", "continue", "debugger", "default",
            "delete", "do", "else", "export", "extends", "finally", "for", "function", "if", "import", "in",
            "instanceof", "let", "new", "return", "static", "super", "switch", "this", "throw", "try", "typeof",
            "var", "void", "while", "yield",
        ),
        "typescript" to listOf(
            "abstract", "as", "async", "await", "break", "case", "catch", "class", "const", "constructor",
            "continue", "declare", "default", "delete", "do", "else", "enum", "export", "extends", "finally",
            "for", "from", "function", "if", "implements", "import", "in", "interface", "keyof", "let", "new",
            "readonly", "return", "static", "super", "switch", "this", "throw", "try", "type", "typeof",
            "var", "void", "while", "yield",
        ),
        "python" to listOf(
            "and", "as", "assert", "async", "await", "break", "class", "continue", "def", "del", "elif",
            "else", "except", "False", "finally", "for", "from", "global", "if", "import", "in", "is",
            "lambda", "None", "nonlocal", "not", "or", "pass", "raise", "return", "True", "try", "while",
            "with", "yield",
        ),
        "html" to listOf(
            "html", "head", "body", "div", "span", "main", "section", "header", "footer", "nav", "a", "p",
            "img", "ul", "ol", "li", "table", "form", "input", "button", "script", "style", "link", "meta",
            "class", "id", "href", "src", "alt", "type", "name", "value",
        ),
        "css" to listOf(
            "display", "flex", "grid", "position", "absolute", "relative", "fixed", "sticky", "margin",
            "padding", "border", "background", "color", "font", "font-size", "font-family", "width",
            "height", "max-width", "min-height", "gap", "align-items", "justify-content", "overflow",
        ),
        "json" to listOf("true", "false", "null"),
        "xml" to listOf("xml", "version", "encoding", "xmlns", "android", "app"),
        "markdown" to listOf("#", "##", "###", "-", "1.", "```", ">", "**", "[]()"),
        "c" to listOf(
            "auto", "break", "case", "char", "const", "continue", "default", "do", "double", "else", "enum",
            "extern", "float", "for", "goto", "if", "inline", "int", "long", "register", "restrict",
            "return", "short", "signed", "sizeof", "static", "struct", "switch", "typedef", "union",
            "unsigned", "void", "volatile", "while",
        ),
        "cpp" to listOf(
            "auto", "bool", "break", "case", "catch", "class", "const", "constexpr", "continue", "decltype",
            "delete", "do", "double", "else", "enum", "explicit", "extern", "false", "float", "for",
            "friend", "if", "inline", "int", "long", "namespace", "new", "noexcept", "nullptr", "operator",
            "override", "private", "protected", "public", "return", "short", "sizeof", "static", "struct",
            "switch", "template", "this", "throw", "true", "try", "typename", "using", "virtual", "void",
            "volatile", "while",
        ),
        "yaml" to listOf("true", "false", "null"),
        "shell" to listOf(
            "case", "do", "done", "elif", "else", "esac", "fi", "for", "function", "if", "in", "local",
            "return", "then", "until", "while", "export", "echo", "cd", "read",
        ),
        "sql" to listOf(
            "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE", "CREATE",
            "TABLE", "ALTER", "DROP", "JOIN", "LEFT", "RIGHT", "INNER", "GROUP", "ORDER", "BY", "LIMIT",
            "PRIMARY", "KEY", "FOREIGN", "REFERENCES", "INDEX", "AND", "OR", "NOT", "NULL",
        ),
    )

    private val snippets: Map<String, List<SnippetTemplate>> = mapOf(
        "kotlin" to listOf(
            SnippetTemplate("fun", "function", "fun \${1:name}(\${2:args}) {\n\t\$0\n}"),
            SnippetTemplate("main", "entry point", "fun main() {\n\t\$0\n}"),
            SnippetTemplate("class", "class", "class \${1:Name} {\n\t\$0\n}"),
            SnippetTemplate("data class", "data class", "data class \${1:Name}(\n\tval \${2:property}: \${3:String}\n)\n\n\$0"),
            SnippetTemplate("if", "if statement", "if (\${1:condition}) {\n\t\$0\n}"),
            SnippetTemplate("for", "for loop", "for (\${1:item} in \${2:items}) {\n\t\$0\n}"),
            SnippetTemplate("when", "when expression", "when (\${1:value}) {\n\t\${2:case} -> \$0\n\telse -> Unit\n}"),
            SnippetTemplate("try", "try/catch", "try {\n\t\$0\n} catch (e: \${1:Exception}) {\n\t\n}"),
        ),
        "java" to listOf(
            SnippetTemplate("main", "main method", "public static void main(String[] args) {\n\t\$0\n}"),
            SnippetTemplate("class", "class", "public class \${1:Name} {\n\t\$0\n}"),
            SnippetTemplate("if", "if statement", "if (\${1:condition}) {\n\t\$0\n}"),
            SnippetTemplate("for", "for loop", "for (int \${1:i} = 0; \${1:i} < \${2:n}; \${1:i}++) {\n\t\$0\n}"),
            SnippetTemplate("try", "try/catch", "try {\n\t\$0\n} catch (\${1:Exception} e) {\n\t\n}"),
        ),
        "javascript" to listOf(
            SnippetTemplate("function", "function", "function \${1:name}(\${2:args}) {\n\t\$0\n}"),
            SnippetTemplate("arrow", "arrow function", "const \${1:name} = (\${2:args}) => {\n\t\$0\n};"),
            SnippetTemplate("log", "console.log", "console.log(\$0);"),
            SnippetTemplate("if", "if statement", "if (\${1:condition}) {\n\t\$0\n}"),
        ),
        "typescript" to listOf(
            SnippetTemplate("interface", "interface", "interface \${1:Name} {\n\t\$0\n}"),
            SnippetTemplate("function", "typed function", "function \${1:name}(\${2:arg}: \${3:string}): \${4:void} {\n\t\$0\n}"),
            SnippetTemplate("arrow", "typed arrow function", "const \${1:name} = (\${2:arg}: \${3:string}): \${4:void} => {\n\t\$0\n};"),
        ),
        "python" to listOf(
            SnippetTemplate("def", "function", "def \${1:name}(\${2:args}):\n\t\$0"),
            SnippetTemplate("class", "class", "class \${1:Name}:\n\tdef __init__(self):\n\t\t\$0"),
            SnippetTemplate("if", "if statement", "if \${1:condition}:\n\t\$0"),
            SnippetTemplate("for", "for loop", "for \${1:item} in \${2:items}:\n\t\$0"),
            SnippetTemplate("try", "try/except", "try:\n\t\$0\nexcept \${1:Exception} as error:\n\tprint(error)"),
            SnippetTemplate("main", "main guard", "def main() -> None:\n\t\$0\n\n\nif __name__ == \"__main__\":\n\tmain()"),
        ),
        "html" to listOf(
            SnippetTemplate("html", "HTML5 document", "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n\t<meta charset=\"utf-8\" />\n\t<title>\${1:Title}</title>\n</head>\n<body>\n\t\$0\n</body>\n</html>"),
            SnippetTemplate("div", "div element", "<div class=\"\${1:name}\">\n\t\$0\n</div>"),
            SnippetTemplate("script", "script tag", "<script src=\"\${1:app.js}\"></script>"),
        ),
        "css" to listOf(
            SnippetTemplate("rule", "CSS rule", ".\${1:class} {\n\t\${2:display}: \${3:flex};\n\t\$0\n}"),
            SnippetTemplate("media", "media query", "@media (min-width: \${1:600px}) {\n\t\$0\n}"),
        ),
        "json" to listOf(
            SnippetTemplate("object", "JSON object", "{\n\t\"\${1:key}\": \${2:value}\n}"),
        ),
        "markdown" to listOf(
            SnippetTemplate("heading", "heading", "## \${1:Heading}"),
            SnippetTemplate("code", "code block", "```\${1:kotlin}\n\$0\n```"),
            SnippetTemplate("link", "link", "[\${1:text}](\${2:url})"),
        ),
        "c" to listOf(
            SnippetTemplate("main", "main function", "int main(int argc, char **argv) {\n\t\$0\n\treturn 0;\n}"),
            SnippetTemplate("for", "for loop", "for (int \${1:i} = 0; \${1:i} < \${2:n}; \${1:i}++) {\n\t\$0\n}"),
        ),
        "cpp" to listOf(
            SnippetTemplate("main", "main function", "int main() {\n\t\$0\n\treturn 0;\n}"),
            SnippetTemplate("class", "class", "class \${1:Name} {\npublic:\n\t\${1:Name}() = default;\n\t\$0\n};"),
        ),
    )

    private val keywordsAll: Set<String> = keywords.values.flatten().toSet()
}
