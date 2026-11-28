# Pocket IDE

A lightweight, Android-first code editor and source-control client for your phone. Pocket IDE
lets you create, browse, edit and version-control projects entirely on the device, offline,
without Android Studio, a compiler or a terminal.

[![Android CI](https://github.com/prexhgaming/pocket-ide/actions/workflows/android-build.yml/badge.svg)](https://github.com/prexhgaming/pocket-ide/actions/workflows/android-build.yml)

## Features

**Projects**

- Recent-project list with create, rename, delete and export
- Project templates (empty, Kotlin, HTML/CSS/JS, Python)
- Import a folder through the Storage Access Framework
- Import a ZIP archive (zip-slip and size protected)
- Clone a Git repository over HTTPS, optionally with an access token

**Editor**

- [Sora Editor](https://github.com/Rosemoe/sora-editor) as the editing engine, embedded with
  `AndroidView` (no custom text engine)
- Multiple open files with tabs, dirty indicators and per-file save state
- Syntax highlighting for Kotlin, Java, Python, JavaScript, TypeScript, HTML, CSS, JSON, XML,
  Markdown, C and C++ using bundled TextMate grammars — fully offline
- Offline completion: scope-aware identifiers, language keywords, snippets with tab stops,
  document words and bracket completion
- Search and replace with regular-expression support
- Undo/redo, bracket matching, auto-indent, line numbers, hardware-keyboard shortcuts
  (including `Ctrl+S` to save)
- Four editor themes (Darcula, Quiet Light, Ayu Dark, Solarized Dark)

**File tree**

- Real project structure with lazy, single-level directory loading
- Expand/collapse, create file/folder, rename, delete, copy, move, refresh
- Hidden-file toggle; `.git` is always hidden
- Git status badges on files and folders

**Source control (JGit)**

- Initialise a repository, stage/unstage, commit with validation
- Unified diff viewer for staged and working-tree changes
- Fetch, pull (fast-forward only), push
- Branch list, create/switch/delete with dirty-tree protection
- Commit history
- Tokens stored with Android Keystore AES-GCM encryption, never in the repository or logs

## Screenshots

Screenshots are intentionally not committed yet. Add phone screenshots of the projects screen,
the editor with the file-tree drawer open, and the source-control screen under
`docs/screenshots/` and reference them here.

## Requirements

- Android 8.0 (API 26) or newer
- ~40 MB of free storage for the app; projects live in app-private storage
- No root, no Android SDK, no Git installation on the device
- Building from source: JDK 17, Android SDK 37 (`platforms;android-37.0` + `build-tools;37.0.0`), Gradle wrapper 9.3.1 (included)

## Download

Every successful CI run on `main` produces a debug APK artifact:

1. Open the [Actions tab](https://github.com/prexhgaming/pocket-ide/actions/workflows/android-build.yml).
2. Select the latest green run on `main`.
3. Download **pocket-ide-debug-apk** and install `app-debug.apk` on your phone
   (you must allow installing apps from unknown sources).

Tagged releases (`v1.0.0`, …) are signed with the release keystore and published under
[Releases](https://github.com/prexhgaming/pocket-ide/releases).

## Build from source

```bash
git clone https://github.com/prexhgaming/pocket-ide.git
cd pocket-ide
./gradlew testDebugUnitTest lintDebug assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Full instructions, including release signing, are in [docs/BUILDING.md](docs/BUILDING.md).

## Documentation

| Document | Contents |
| --- | --- |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Layers, package structure, state management, threading |
| [docs/BUILDING.md](docs/BUILDING.md) | Toolchain, Gradle commands, release builds, troubleshooting |
| [docs/EDITOR.md](docs/EDITOR.md) | Sora Editor integration, languages, themes, completion wiring |
| [docs/FILESYSTEM.md](docs/FILESYSTEM.md) | Workspace layout, SAF import/export, file operations, errors |
| [docs/GIT.md](docs/GIT.md) | JGit operations, authentication, safety rules, limitations |
| [docs/AUTOCOMPLETE.md](docs/AUTOCOMPLETE.md) | Completion sources, ranking, snippets, performance |
| [docs/CI_CD.md](docs/CI_CD.md) | Workflows, artifacts, releases, signing secrets |
| [docs/SECURITY.md](docs/SECURITY.md) | Credential storage, logging policy, dependency security |
| [docs/LIBRARIES.md](docs/LIBRARIES.md) | Dependency inventory with versions, licences and reasons |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Planned work and known limitations |

## Contributing

1. Fork the repository and create a branch (`feat/...`, `fix/...`).
2. Keep the layering: UI → ViewModel → repository/use case → data. No file or Git work on the
   main thread.
3. Add unit tests for logic that does not need a device (file operations, completion, Git).
4. Run `./gradlew testDebugUnitTest lintDebug assembleDebug` before opening a pull request.
5. Describe the user-visible change and the tests you ran.

Please do not commit keystores, tokens or generated APKs.

## Licence

Pocket IDE source code is released under the [Apache License 2.0](LICENSE).

Bundled third-party components keep their own licences:

- **Sora Editor** — LGPL-2.1 (dynamic linking, unmodified AAR from Maven Central)
- **Eclipse JGit** — Eclipse Public License 2.0
- **TextMate grammars** — MIT/Apache-2.0, sourced from the Sora Editor sample assets and
  Microsoft VS Code (see [docs/LIBRARIES.md](docs/LIBRARIES.md))

See [docs/LIBRARIES.md](docs/LIBRARIES.md) for the complete inventory.
