package com.pocketide.core.filesystem

/**
 * File-type knowledge: which editor language a file belongs to, which TextMate scope the
 * Sora Editor grammar registry should use, and whether a name is a known binary type.
 *
 * Keeping this mapping in one place means the file tree, editor tabs and completion engine
 * always agree about a file's language.
 */
data class LanguageSpec(
    val id: String,
    val displayName: String,
    /** Scope name as declared by the bundled TextMate grammar; null means "plain text". */
    val textMateScope: String?,
    val lineComment: String? = null,
    val blockCommentStart: String? = null,
    val blockCommentEnd: String? = null,
)

object FileTypes {

    private val PLAIN_TEXT = LanguageSpec("plaintext", "Plain text", null)

    private val byExtension: Map<String, LanguageSpec> = buildMap {
        register(LanguageSpec("kotlin", "Kotlin", "source.kotlin", "//", "/*", "*/"), "kt", "kts")
        register(LanguageSpec("java", "Java", "source.java", "//", "/*", "*/"), "java")
        register(LanguageSpec("javascript", "JavaScript", "source.js", "//", "/*", "*/"), "js", "mjs", "cjs", "jsx")
        register(LanguageSpec("typescript", "TypeScript", "source.ts", "//", "/*", "*/"), "ts", "tsx")
        register(LanguageSpec("python", "Python", "source.python", "#"), "py", "pyw")
        register(LanguageSpec("html", "HTML", "text.html.basic", null, "<!--", "-->"), "html", "htm", "xhtml")
        register(LanguageSpec("css", "CSS", "source.css", null, "/*", "*/"), "css", "scss", "sass", "less")
        register(LanguageSpec("json", "JSON", "source.json", "//"), "json", "jsonc", "webmanifest")
        register(LanguageSpec("xml", "XML", "text.xml", null, "<!--", "-->"), "xml", "plist", "svg")
        register(LanguageSpec("markdown", "Markdown", "text.html.markdown", null, "<!--", "-->"), "md", "markdown", "mdx")
        register(LanguageSpec("c", "C", "source.c", "//", "/*", "*/"), "c", "h")
        register(LanguageSpec("cpp", "C++", "source.cpp", "//", "/*", "*/"), "cpp", "cc", "cxx", "hpp", "hh", "hxx")
        register(LanguageSpec("yaml", "YAML", "source.yaml", "#"), "yml", "yaml")
        register(LanguageSpec("shell", "Shell", "source.shell", "#"), "sh", "bash", "zsh", "fish")
        register(LanguageSpec("sql", "SQL", "source.sql", "--", "/*", "*/"), "sql")
        register(LanguageSpec("properties", "Properties", null, "#"), "properties", "env", "conf", "ini", "toml")
        register(LanguageSpec("gradle", "Gradle", null, "//"), "gradle")
    }

    private val binaryExtensions = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "heic",
        "zip", "gz", "tar", "rar", "7z", "apk", "aar", "jar", "class", "dex",
        "pdf", "mp3", "mp4", "m4a", "wav", "ogg", "webm", "mov",
        "ttf", "otf", "woff", "woff2", "so", "a", "o", "bin", "db", "sqlite",
    )

    fun extensionOf(name: String): String =
        name.substringAfterLast('.', "").lowercase()

    fun languageFor(fileName: String): LanguageSpec =
        byExtension[extensionOf(fileName)] ?: PLAIN_TEXT

    fun languageForId(languageId: String): LanguageSpec =
        byExtension.values.firstOrNull { it.id == languageId } ?: PLAIN_TEXT

    fun isProbablyBinary(fileName: String): Boolean = extensionOf(fileName) in binaryExtensions

    /** True when the extension is a type we ship a TextMate grammar for. */
    fun hasGrammar(fileName: String): Boolean = languageFor(fileName).textMateScope != null
}

/** Registers one language under several extensions. */
private fun MutableMap<String, LanguageSpec>.register(spec: LanguageSpec, vararg extensions: String) {
    extensions.forEach { extension -> put(extension, spec) }
}
