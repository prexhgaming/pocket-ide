# AGENTS.md — notes for future sessions

Facts about this project that are not obvious from the code.

## Build & test (CI only)

- **Do not set up a local toolchain.** There is no Android SDK or Gradle install in the
  sandbox, and downloading them exhausts memory. All building/testing happens on GitHub
  Actions — push and watch with `gh run list` / `gh run view <id> --log-failed`.
- Only `gh` and plain shell tools are used locally. `git push origin main` triggers CI.

## Toolchain pitfalls (already solved — do not regress)

- **AGP 9 + built-in Kotlin:** `gradle.properties` sets `android.builtInKotlin=false` **and**
  `android.newDsl=false`. Both are required together: AGP 9 bundles Kotlin 2.2.10, but Sora
  Editor 0.24.7 needs Kotlin 2.4.x. Applying `org.jetbrains.kotlin.android` without disabling
  built-in Kotlin fails the build outright.
- **AGP 9.1.1 requires Gradle 9.3.1** — the wrapper is pinned to it deliberately.
- **SDK package name:** API 37 is published as `platforms;android-37.0`, *not*
  `platforms;android-37`. `sdkmanager` fails on the latter.
- **JGit packaging:** `org.eclipse.jgit` and `org.eclipse.jgit.http.apache` both ship
  `OSGI-INF/l10n/plugin.properties`, so `packaging { resources { excludes += "OSGI-INF/**" } }`
  is required or `mergeDebugJavaResource` fails.
- Workflows must not pass `--stacktrace` (user preference).

## Code conventions

- Core logic (`core/filesystem`, `core/git`, `core/editor`, `core/workspace`) is pure JVM
  Kotlin so it is unit-tested on the JVM. Android types stay in `data/`, `di/`, `feature/`.
- `GitStatusSummary` computed properties live in the class body, not the constructor.
