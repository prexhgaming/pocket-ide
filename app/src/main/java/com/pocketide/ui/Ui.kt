package com.pocketide.ui

/** A one-shot message for snackbars. [id] lets the UI show each message exactly once. */
data class UiMessage(
    val text: String,
    val isError: Boolean = false,
    val id: Long = System.nanoTime(),
)

/** Shared spacing and sizing constants so screens stay visually consistent. */
object Dimens {
    const val SCREEN_PADDING = 16
    const val CARD_CORNER = 16
    const val SMALL_CORNER = 10
    const val ICON_BUTTON = 40
    const val TREE_INDENT = 16
}

/** Formats a byte count for the file tree and project cards. */
fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB")
    var value = bytes / 1024.0
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return String.format("%.1f %s", value, units[index])
}
