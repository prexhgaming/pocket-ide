package com.pocketide.core.editor

import android.content.Context
import android.util.Log
import com.pocketide.core.filesystem.FileTypes
import com.pocketide.domain.model.EditorSettings
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.langs.textmate.TextMateColorScheme
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage
import io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry
import io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry
import io.github.rosemoe.sora.langs.textmate.registry.model.DefaultGrammarDefinition
import io.github.rosemoe.sora.langs.textmate.registry.model.GrammarDefinition
import io.github.rosemoe.sora.langs.textmate.registry.model.ThemeModel
import io.github.rosemoe.sora.langs.textmate.registry.provider.AssetsFileResolver
import org.eclipse.tm4e.core.registry.IGrammarSource
import org.eclipse.tm4e.core.registry.IThemeSource

/**
 * Owns Sora's TextMate registries and creates editor languages.
 *
 * Grammars and themes are bundled in `assets/textmate`, so highlighting works fully offline.
 * Registration happens once, off the main thread, and each grammar is loaded defensively:
 * a broken grammar disables highlighting for that language only instead of breaking the IDE.
 */
object EditorLanguageRegistry {

    private const val TAG = "EditorLanguages"
    private const val ASSET_ROOT = "textmate"

    private val themeSpecs = listOf(
        ThemeSpec("darcula", "Darcula", isDark = true),
        ThemeSpec("quietlight", "Quiet Light", isDark = false),
        ThemeSpec("ayu-dark", "Ayu Dark", isDark = true),
        ThemeSpec("solarized_dark", "Solarized Dark", isDark = true),
    )

    private val grammarSpecs = listOf(
        GrammarSpec("textmate/java/syntaxes/java.tmLanguage.json", "java", "source.java", "textmate/java/language-configuration.json"),
        GrammarSpec("textmate/kotlin/syntaxes/Kotlin.tmLanguage", "kotlin", "source.kotlin", "textmate/kotlin/language-configuration.json"),
        GrammarSpec("textmate/python/syntaxes/python.tmLanguage.json", "python", "source.python", "textmate/python/language-configuration.json"),
        GrammarSpec("textmate/xml/syntaxes/xml.tmLanguage.json", "xml", "text.xml", "textmate/xml/language-configuration.json"),
        GrammarSpec(
            path = "textmate/html/syntaxes/html.tmLanguage.json",
            name = "html",
            scopeName = "text.html.basic",
            configurationPath = "textmate/html/language-configuration.json",
            embeddedLanguages = mapOf("source.js" to "javascript"),
        ),
        GrammarSpec("textmate/javascript/syntaxes/JavaScript.tmLanguage.json", "javascript", "source.js", "textmate/javascript/language-configuration.json"),
        GrammarSpec(
            path = "textmate/markdown/syntaxes/markdown.tmLanguage.json",
            name = "markdown",
            scopeName = "text.html.markdown",
            configurationPath = "textmate/markdown/language-configuration.json",
            embeddedLanguages = mapOf(
                "meta.embedded.block.html" to "html",
                "source.js" to "javascript",
                "meta.embedded.block.java" to "java",
                "meta.embedded.block.xml" to "xml",
                "meta.embedded.block.python" to "python",
            ),
        ),
        GrammarSpec("textmate/json/syntaxes/json.tmLanguage.json", "json", "source.json", "textmate/json/language-configuration.json"),
        GrammarSpec("textmate/css/syntaxes/css.tmLanguage.json", "css", "source.css", "textmate/css/language-configuration.json"),
        GrammarSpec("textmate/c/syntaxes/c.tmLanguage.json", "c", "source.c", "textmate/c/language-configuration.json"),
        GrammarSpec("textmate/cpp/syntaxes/cpp.tmLanguage.json", "cpp", "source.cpp", "textmate/cpp/language-configuration.json"),
        GrammarSpec("textmate/typescript/syntaxes/TypeScript.tmLanguage.json", "typescript", "source.ts", "textmate/typescript/language-configuration.json"),
    )

    @Volatile
    private var initialised = false

    @Volatile
    private var availableScopes: Set<String> = emptySet()

    /** Loads themes and grammars. Safe to call repeatedly; only the first call does work. */
    @Synchronized
    fun initialise(context: Context) {
        if (initialised) return
        val assets = context.applicationContext.assets
        FileProviderRegistry.getInstance().addFileProvider(AssetsFileResolver(assets))

        val themeRegistry = ThemeRegistry.getInstance()
        themeSpecs.forEach { spec ->
            val path = "$ASSET_ROOT/${spec.id}.json"
            runCatching {
                val stream = FileProviderRegistry.getInstance().tryGetInputStream(path)
                    ?: error("Missing theme asset $path")
                themeRegistry.loadTheme(
                    ThemeModel(IThemeSource.fromInputStream(stream, path, null), spec.id).apply {
                        isDark = spec.isDark
                    },
                )
            }.onFailure { error -> Log.w(TAG, "Theme ${spec.id} could not be loaded", error) }
        }
        runCatching { themeRegistry.setTheme(themeSpecs.first().id) }

        val grammarRegistry = GrammarRegistry.getInstance()
        val loaded = LinkedHashSet<String>()
        grammarSpecs.forEach { spec ->
            runCatching {
                grammarRegistry.loadGrammar(spec.toDefinition())
                loaded += spec.scopeName
            }.onFailure { error ->
                Log.w(TAG, "Grammar ${spec.scopeName} could not be loaded", error)
            }
        }
        availableScopes = loaded
        initialised = true
        Log.i(TAG, "Editor languages ready: ${loaded.size}/${grammarSpecs.size} grammars")
    }

    fun themeOptions(): List<ThemeOption> =
        themeSpecs.map { ThemeOption(it.id, it.label, it.isDark) }

    fun isGrammarAvailable(scope: String?): Boolean = scope != null && scope in availableScopes

    /**
     * Builds the language for a file. A [PocketLanguage] is always returned, so completion and
     * editing keep working even when no grammar is bundled for the file extension.
     */
    fun languageFor(fileName: String, settingsProvider: () -> EditorSettings): Language {
        val spec = FileTypes.languageFor(fileName)
        val delegate = createTextMateLanguage(spec.textMateScope)
        return PocketLanguage(delegate, spec.id, settingsProvider)
    }

    fun colorScheme(): TextMateColorScheme = TextMateColorScheme.create(ThemeRegistry.getInstance())

    fun applyTheme(themeId: String) {
        runCatching { ThemeRegistry.getInstance().setTheme(themeId) }
    }

    fun currentThemeId(): String =
        runCatching { ThemeRegistry.getInstance().currentThemeModel?.name }.getOrNull() ?: "darcula"

    private fun createTextMateLanguage(scope: String?): Language? {
        if (scope == null || !isGrammarAvailable(scope)) return null
        return runCatching { TextMateLanguage.create(scope, true) }
            .onFailure { error -> Log.w(TAG, "Falling back to plain text for scope $scope", error) }
            .getOrNull()
    }

    private fun GrammarSpec.toDefinition(): GrammarDefinition {
        val stream = FileProviderRegistry.getInstance().tryGetInputStream(path)
            ?: error("Missing grammar asset $path")
        val source = IGrammarSource.fromInputStream(stream, path, null)
        val definition = DefaultGrammarDefinition.withLanguageConfiguration(
            source,
            configurationPath,
            name,
            scopeName,
        )
        return if (embeddedLanguages.isEmpty()) definition else definition.withEmbeddedLanguages(embeddedLanguages)
    }

    private data class GrammarSpec(
        val path: String,
        val name: String,
        val scopeName: String,
        val configurationPath: String,
        val embeddedLanguages: Map<String, String> = emptyMap(),
    )

    private data class ThemeSpec(val id: String, val label: String, val isDark: Boolean)

    data class ThemeOption(val id: String, val label: String, val isDark: Boolean)
}
