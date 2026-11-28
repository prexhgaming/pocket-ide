# Architecture

Pocket IDE is a single-activity Jetpack Compose application with a deliberate, small layering.
The goal is a codebase that can be extended (LSP, SSH remotes, more grammars) without turning
into a framework.

## Layers

```
┌──────────────────────────────────────────────────────────────┐
│ feature/ (Compose screens + ViewModels)                      │
│  projects · explorer · editor · sourcecontrol · settings     │
├──────────────────────────────────────────────────────────────┤
│ domain/ (models + validation rules, no Android dependencies) │
├──────────────────────────────────────────────────────────────┤
│ core/ (filesystem · git · editor · workspace · security)     │
├──────────────────────────────────────────────────────────────┤
│ data/ (local persistence: project registry, settings)        │
└──────────────────────────────────────────────────────────────┘
```

Dependencies point downwards only: a screen never talks to JGit directly, and `core` never
imports a Compose type. The two exceptions are intentional and isolated:

- `core/editor` uses Sora Editor types because it *is* the editor adapter.
- `core/security` uses the Android Keystore because that is the only place credentials may live.

## Package structure

```
com.pocketide
├── app/                     MainActivity, navigation, application class
├── core/
│   ├── editor/              Sora integration, language registry, completion engine
│   ├── filesystem/          ProjectFileSystem, ZIP import/export, file-type mapping
│   ├── git/                 GitService (JGit), status mapping, validation, error sanitising
│   ├── security/            Keystore-backed credential storage
│   └── workspace/           WorkspaceManager, project templates
├── data/local/              ProjectRegistry (+ codec), SettingsStore
├── di/                      AppContainer (single dependency container)
├── domain/model/            Project, FileNode, OpenFile, Git* models, EditorSettings
├── feature/
│   ├── projects/            ProjectsScreen + ProjectsViewModel
│   ├── explorer/            FileTreeDrawer + ExplorerViewModel
│   ├── editor/              EditorScreen, SoraCodeEditor, settings sheet, EditorViewModel
│   ├── sourcecontrol/       SourceControlScreen + SourceControlViewModel
│   └── settings/            SettingsScreen
└── ui/                      Theme, shared UI helpers
```

A single Gradle module is used on purpose. The packages already isolate concerns, and separate
modules would slow the CI build without adding isolation that this codebase needs yet. If LSP or
an SSH transport is added, `core:git` and `core:editor` are the natural extraction points.

## Repository pattern

There is no interface for every class; the pattern is applied where substitution matters:

- `ProjectRegistry` (interface) — SharedPreferences implementation for the app, in-memory
  implementation for unit tests.
- `ProjectFileSystem` — a class, but constructed per project and free of Android types, so it is
  exercised by JVM tests against real temporary directories.
- `GitService` — a class wrapping JGit; also pure JVM, so integration tests run real Git
  operations without a device.
- `AppContainer` — owns the single instances (workspace, settings, credentials) and creates
  per-project filesystem/Git objects.

## State management

- Each screen has one `ViewModel` exposing a single immutable `UiState` via `StateFlow`.
- Compose collects with `collectAsStateWithLifecycle()`; no state is stored in composables
  except transient UI state (dialogs, expanded menus, search text).
- Dirty-file state is derived (`OpenFile.isDirty = content != savedContent`), never stored twice.
- One-shot messages use `UiMessage(id)` so a snackbar is shown once and not on recomposition.
- ViewModels are keyed per project (`key = "editor-$projectId"`), so switching projects does not
  leak tabs between them.

## Background work

Every filesystem, ZIP and Git operation runs on `Dispatchers.IO`:

- `ProjectsViewModel` — create/import/clone/export wrapped in `runBusy`, with callbacks
  marshalled back to the main dispatcher before navigation.
- `ExplorerViewModel` — directory reads on expand, never a recursive project scan.
- `EditorViewModel` — file reads and atomic writes on IO; typing stays in memory until save.
- `SourceControlViewModel` — all JGit calls, with results and sanitised errors returned to state.
- `EditorLanguageRegistry.initialise` — grammar/theme loading on IO before the editor is shown.

The main thread only performs Compose rendering and small registry lookups.

## Editor boundary

Sora Editor is an Android `View` with its own text model, undo stack, selection and IME
handling. `SoraCodeEditor` hosts it through `AndroidView` and owns exactly four concerns:
initialising TextMate registries, pushing content for the active file, forwarding
content/selection changes, and applying settings. Everything else (editing, highlighting,
completion popup, snippets, search) is Sora's own implementation.

## Data flow example: saving a file

```
Editor keystroke → Sora ContentChangeEvent → SoraCodeEditor.onContentChanged
    → EditorViewModel.onContentChanged (in-memory OpenFile.content)
        → user taps Save → EditorViewModel.save
            → Dispatchers.IO → ProjectFileSystem.writeText (temp file + rename)
                → state update (savedContent = content) → status bar shows "Saved"
```

## Failure handling

- Expected failures throw typed exceptions (`FileSystemException`, `GitException`,
  `ZipImportException`) with user-readable messages.
- Git messages pass through `GitErrorSanitizer`, which strips tokens and URL credentials.
- Corrupt persistence (project JSON, credential entries) degrades to an empty list / a removed
  entry instead of a crash.
- A missing grammar falls back to plain text for that file; the rest of the IDE keeps working.
