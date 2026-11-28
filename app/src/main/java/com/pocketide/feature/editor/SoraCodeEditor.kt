package com.pocketide.feature.editor

import android.graphics.Typeface
import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.pocketide.core.editor.EditorLanguageRegistry
import com.pocketide.core.editor.PocketLanguage
import com.pocketide.domain.model.EditorSettings
import com.pocketide.domain.model.OpenFile
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.KeyBindingEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.langs.textmate.TextMateColorScheme
import io.github.rosemoe.sora.widget.CodeEditor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Sora Editor hosted in Compose through [AndroidView].
 *
 * Sora is an Android `View` with its own text engine, so it must not be replaced by a Compose
 * text field. This wrapper owns exactly four responsibilities:
 * 1. initialise the TextMate registries (once, on IO),
 * 2. push the active file's content into the editor without echoing change events,
 * 3. forward content/selection changes to the ViewModel,
 * 4. apply editor settings (font size, wrap, line numbers, theme).
 */
@Composable
fun SoraCodeEditor(
    file: OpenFile?,
    settings: EditorSettings,
    onEditorReady: (CodeEditor) -> Unit,
    onContentChanged: (String) -> Unit,
    onCursorMoved: (line: Int, column: Int) -> Unit,
    onSaveRequested: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var languagesReady by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { EditorLanguageRegistry.initialise(context) }
        languagesReady = true
    }

    if (!languagesReady) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    var editor by remember { mutableStateOf<CodeEditor?>(null) }
    val suppressEvents = remember { mutableStateOf(false) }
    val currentSettings by rememberUpdatedState(settings)
    val currentOnContentChanged by rememberUpdatedState(onContentChanged)
    val currentOnCursorMoved by rememberUpdatedState(onCursorMoved)
    val currentOnSaveRequested by rememberUpdatedState(onSaveRequested)

    val language: Language? = remember(file?.path) {
        file?.let { EditorLanguageRegistry.languageFor(it.name) { currentSettings } }
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            CodeEditor(ctx).apply {
                setTypefaceText(Typeface.MONOSPACE)
                setLineNumberEnabled(currentSettings.lineNumbers)
                setWordwrap(currentSettings.wordWrap)
                setTextSize(currentSettings.fontSizeSp)
                colorScheme = EditorLanguageRegistry.colorScheme()
                setEditorLanguage(language)

                subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
                    if (!suppressEvents.value) {
                        currentOnContentChanged(text.toString())
                    }
                }
                subscribeEvent(SelectionChangeEvent::class.java) { _, _ ->
                    currentOnCursorMoved(cursor.leftLine, cursor.leftColumn)
                }
                subscribeEvent(KeyBindingEvent::class.java) { event, _ ->
                    val ctrlPressed = (event.metaState and KeyEvent.META_CTRL_ON) != 0
                    if (ctrlPressed && event.keyCode == KeyEvent.KEYCODE_S) {
                        event.result = true
                        currentOnSaveRequested()
                    }
                }
                editor = this
            }
        },
        update = { view ->
            editor = view
        },
    )

    LaunchedEffect(editor) {
        editor?.let(onEditorReady)
    }

    // Content is pushed only when the active file changes, never on every recomposition.
    LaunchedEffect(editor, file?.path) {
        val currentEditor = editor ?: return@LaunchedEffect
        val openFile = file ?: return@LaunchedEffect
        if (currentEditor.text.toString() == openFile.content) return@LaunchedEffect
        suppressEvents.value = true
        try {
            currentEditor.setText(openFile.content)
        } finally {
            suppressEvents.value = false
        }
    }

    LaunchedEffect(editor, language) {
        editor?.setEditorLanguage(language)
    }

    LaunchedEffect(editor, settings.fontSizeSp) {
        editor?.setTextSize(settings.fontSizeSp)
    }

    LaunchedEffect(editor, settings.wordWrap) {
        editor?.setWordwrap(settings.wordWrap)
    }

    LaunchedEffect(editor, settings.lineNumbers) {
        editor?.setLineNumberEnabled(settings.lineNumbers)
    }

    LaunchedEffect(editor, settings.themeName) {
        val currentEditor = editor ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { EditorLanguageRegistry.applyTheme(settings.themeName) }
        currentEditor.colorScheme = TextMateColorScheme.create(
            io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry.getInstance(),
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            (language as? PocketLanguage)?.destroy()
            editor?.release()
            editor = null
        }
    }
}
