package app.palmwright.ui

/** The screens. Each has a text of its own, so that Android can bring the app back where it was. */
sealed class Place(val text: String) {
    data object Home : Place("home")
    data object Settings : Place("settings")
    /** `key` stays the same when a new thread gets its number, so that the screen stays too. */
    data class Chat(val id: String?, val folder: String?, val start: String = "", val key: String = id ?: "new${System.nanoTime()}") : Place("chat\n${id ?: ""}\n${folder ?: ""}\n$key")
    data class Files(val folder: String) : Place("files\n$folder")
    data class File(val folder: String, val path: String) : Place("file\n$folder\n$path")
    data class Changes(val id: String) : Place("changes\n$id")
    data class Shell(val folder: String) : Place("shell\n$folder")

    companion object {
        fun of(text: String): Place {
            val p = text.split('\n')
            return when (p[0]) { "settings" -> Settings; "chat" -> Chat(p[1].ifEmpty { null }, p[2].ifEmpty { null }, key = p[3]); "files" -> Files(p[1]); "file" -> File(p[1], p[2]); "changes" -> Changes(p[1]); "shell" -> Shell(p[1]); else -> Home }
        }
    }
}
