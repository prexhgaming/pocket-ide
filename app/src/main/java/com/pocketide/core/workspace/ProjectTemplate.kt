package com.pocketide.core.workspace

import com.pocketide.core.filesystem.ProjectFileSystem

/**
 * Starter content for new projects. Templates only write plain files through the project
 * filesystem, so they are covered by the same path-safety rules as any other write.
 */
enum class ProjectTemplate(val id: String, val label: String) {
    EMPTY("empty", "Empty project") {
        override fun writeInto(fileSystem: ProjectFileSystem, projectName: String) {
            fileSystem.writeText("README.md", readme(projectName, "An empty Pocket IDE project."))
        }
    },
    KOTLIN("kotlin", "Kotlin") {
        override fun writeInto(fileSystem: ProjectFileSystem, projectName: String) {
            fileSystem.writeText(
                "src/main.kt",
                """
                |fun main() {
                |    val greeting = buildGreeting("$projectName")
                |    println(greeting)
                |}
                |
                |fun buildGreeting(name: String): String = "Hello from ${'$'}name"
                |""".trimMargin(),
            )
            fileSystem.writeText(
                "src/utils.kt",
                """
                |fun String.shout(): String = uppercase() + "!"
                |
                |fun sum(vararg values: Int): Int = values.sum()
                |""".trimMargin(),
            )
            fileSystem.writeText("README.md", readme(projectName, "A Kotlin project created with Pocket IDE."))
        }
    },
    WEB("web", "HTML / CSS / JS") {
        override fun writeInto(fileSystem: ProjectFileSystem, projectName: String) {
            fileSystem.writeText(
                "index.html",
                """
                |<!DOCTYPE html>
                |<html lang="en">
                |<head>
                |    <meta charset="utf-8" />
                |    <meta name="viewport" content="width=device-width, initial-scale=1" />
                |    <title>$projectName</title>
                |    <link rel="stylesheet" href="styles.css" />
                |</head>
                |<body>
                |    <main>
                |        <h1>$projectName</h1>
                |        <p>Edit this page directly on your phone.</p>
                |        <button id="greet">Say hello</button>
                |        <output id="result"></output>
                |    </main>
                |    <script src="app.js"></script>
                |</body>
                |</html>
                |""".trimMargin(),
            )
            fileSystem.writeText(
                "styles.css",
                """
                |:root {
                |    color-scheme: light dark;
                |    font-family: system-ui, sans-serif;
                |}
                |
                |main {
                |    max-width: 40rem;
                |    margin: 0 auto;
                |    padding: 1.5rem;
                |}
                |
                |button {
                |    padding: 0.6rem 1rem;
                |    border-radius: 0.5rem;
                |}
                |""".trimMargin(),
            )
            fileSystem.writeText(
                "app.js",
                """
                |const button = document.getElementById("greet");
                |const output = document.getElementById("result");
                |
                |button?.addEventListener("click", () => {
                |    output.textContent = "Hello from $projectName";
                |});
                |""".trimMargin(),
            )
            fileSystem.writeText("README.md", readme(projectName, "A static web project created with Pocket IDE."))
        }
    },
    PYTHON("python", "Python") {
        override fun writeInto(fileSystem: ProjectFileSystem, projectName: String) {
            fileSystem.writeText(
                "main.py",
                """
                |from utils import shout
                |
                |
                |def main() -> None:
                |    print(shout("$projectName"))
                |
                |
                |if __name__ == "__main__":
                |    main()
                |""".trimMargin(),
            )
            fileSystem.writeText(
                "utils.py",
                """
                |def shout(text: str) -> str:
                |    return text.upper() + "!"
                |""".trimMargin(),
            )
            fileSystem.writeText("README.md", readme(projectName, "A Python project created with Pocket IDE."))
        }
    },
    ;

    abstract fun writeInto(fileSystem: ProjectFileSystem, projectName: String)

    companion object {
        fun fromId(id: String): ProjectTemplate = entries.firstOrNull { it.id == id } ?: EMPTY
    }
}

/** Shared README content for the starter templates. */
private fun readme(projectName: String, description: String): String =
    """
    |# $projectName
    |
    |$description
    |
    |Created with Pocket IDE.
    |
    |## Getting started
    |
    |1. Open the file tree and pick a file.
    |2. Edit and save with the toolbar button.
    |3. Open **Source control** to initialise a repository and commit your work.
    |""".trimMargin()
