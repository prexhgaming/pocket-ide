package com.pocketide.core.editor

import android.os.Bundle
import com.pocketide.domain.model.EditorSettings
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.lang.QuickQuoteHandler
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.completion.CompletionItemKind
import io.github.rosemoe.sora.lang.completion.CompletionPublisher
import io.github.rosemoe.sora.lang.completion.SimpleCompletionItem
import io.github.rosemoe.sora.lang.completion.SimpleSnippetCompletionItem
import io.github.rosemoe.sora.lang.completion.SnippetDescription
import io.github.rosemoe.sora.lang.completion.snippet.CodeSnippet
import io.github.rosemoe.sora.lang.format.Formatter
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandler
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.SymbolPairMatch

/**
 * Sora [Language] wrapper that adds Pocket IDE's offline completion on top of any delegate
 * language (a TextMate language when a grammar exists, `null` for plain text).
 *
 * Using Sora's own `requireAutoComplete` hook means no custom editor or completion UI is
 * needed: the editor renders and filters the items, including tab-stop snippets.
 */
class PocketLanguage(
    private val delegate: Language?,
    private val languageId: String,
    private val settingsProvider: () -> EditorSettings = { EditorSettings() },
) : Language {

    private val fallback = EmptyLanguage()

    override fun getAnalyzeManager(): AnalyzeManager = delegate?.analyzeManager ?: fallback.analyzeManager

    override fun getInterruptionLevel(): Int =
        delegate?.interruptionLevel ?: Language.INTERRUPTION_LEVEL_SLIGHT

    override fun getIndentAdvance(content: ContentReference, line: Int, column: Int): Int =
        delegate?.getIndentAdvance(content, line, column) ?: 0

    override fun getIndentAdvance(
        content: ContentReference,
        line: Int,
        column: Int,
        spaceCountOnLine: Int,
        tabCountOnLine: Int,
    ): Int = delegate?.getIndentAdvance(content, line, column, spaceCountOnLine, tabCountOnLine)
        ?: getIndentAdvance(content, line, column)

    override fun useTab(): Boolean = delegate?.useTab() ?: false

    override fun getFormatter(): Formatter = delegate?.formatter ?: EmptyLanguage.EmptyFormatter.INSTANCE

    override fun getSymbolPairs(): SymbolPairMatch =
        delegate?.symbolPairs ?: EmptyLanguage.EMPTY_SYMBOL_PAIRS

    override fun getNewlineHandlers(): Array<NewlineHandler>? = delegate?.newlineHandlers

    override fun getQuickQuoteHandler(): QuickQuoteHandler? = delegate?.quickQuoteHandler

    override fun destroy() {
        delegate?.destroy()
    }

    override fun requireAutoComplete(
        content: ContentReference,
        position: CharPosition,
        publisher: CompletionPublisher,
        extraArguments: Bundle,
    ) {
        if (!settingsProvider().softKeyboardSuggestions) return

        // Let the delegate (TextMate) publish its own identifier suggestions first.
        runCatching { delegate?.requireAutoComplete(content, position, publisher, extraArguments) }

        val snapshot = snapshotOf(content)
        val suggestions = CompletionEngine.suggestions(
            text = snapshot,
            line = position.line,
            column = position.column,
            languageId = languageId,
        )
        suggestions.forEach { suggestion ->
            if (suggestion.isSnippet) {
                val item = SimpleSnippetCompletionItem(
                    suggestion.label,
                    suggestion.detail,
                    buildSnippetDescription(suggestion.insertText, suggestion.prefixLength),
                )
                item.kind = CompletionItemKind.Snippet
                publisher.addItem(item)
            } else {
                val item = SimpleCompletionItem(
                    suggestion.label,
                    suggestion.detail,
                    suggestion.prefixLength,
                    suggestion.insertText,
                )
                item.kind = when (suggestion.kind) {
                    SuggestionKind.KEYWORD -> CompletionItemKind.Keyword
                    SuggestionKind.SCOPE -> CompletionItemKind.Variable
                    SuggestionKind.BRACKET -> CompletionItemKind.Operator
                    else -> CompletionItemKind.Identifier
                }
                publisher.addItem(item)
            }
        }
        publisher.updateList()
    }

    /** Bounded copy of the document so completion never walks a huge file. */
    private fun snapshotOf(content: ContentReference): String {
        val lineCount = minOf(content.lineCount, MAX_SNAPSHOT_LINES)
        val builder = StringBuilder()
        for (line in 0 until lineCount) {
            if (builder.length > MAX_SNAPSHOT_CHARS) break
            builder.append(content.getLine(line)).append('\n')
        }
        return builder.toString()
    }

    /** Converts `$1` / `${1:placeholder}` tab stops into a Sora [CodeSnippet]. */
    private fun buildSnippetDescription(template: String, prefixLength: Int): SnippetDescription {
        val builder = CodeSnippet.Builder()
        var index = 0
        while (index < template.length) {
            val char = template[index]
            if (char == '$' && index + 1 < template.length) {
                val next = template[index + 1]
                if (next == '{') {
                    val end = template.indexOf('}', index + 2)
                    if (end > index) {
                        val body = template.substring(index + 2, end)
                        val id = body.substringBefore(':').toIntOrNull()
                        if (id != null) {
                            val default = if (body.contains(':')) body.substringAfter(':') else ""
                            builder.addPlaceholder(id, default)
                            index = end + 1
                            continue
                        }
                    }
                } else if (next.isDigit()) {
                    builder.addPlaceholder(next.digitToInt())
                    index += 2
                    continue
                }
            }
            val start = index
            while (index < template.length) {
                val current = template[index]
                val isTabStop = current == '$' && index + 1 < template.length &&
                    (template[index + 1].isDigit() || template[index + 1] == '{')
                if (isTabStop) break
                index++
            }
            if (index > start) builder.addPlainText(template.substring(start, index))
        }
        return SnippetDescription(prefixLength, builder.build(), true)
    }

    companion object {
        private const val MAX_SNAPSHOT_LINES = 4_000
        private const val MAX_SNAPSHOT_CHARS = 200_000
    }
}
