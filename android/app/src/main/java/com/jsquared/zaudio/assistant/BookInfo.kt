package com.jsquared.zaudio.assistant

enum class ReadState { NOT_STARTED, IN_PROGRESS, FINISHED }

/**
 * The few facts about a book that the assistant works with. Screens fill this
 * from the server's items; the assistant never changes the library by itself.
 */
data class BookInfo(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val authors: List<String> = emptyList(),
    val series: String? = null,
    val sequence: Double? = null,
    val genres: List<String> = emptyList(),
    val description: String = "",
    val year: Int? = null,
    val durationSeconds: Long = 0L,
    val progress: Double = 0.0,
    val finished: Boolean = false,
    val addedAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long? = null,
    val hasCover: Boolean = false,
    val narrators: List<String> = emptyList(),
) {
    val author: String get() = authors.firstOrNull() ?: ""

    val narrator: String get() = narrators.firstOrNull() ?: ""

    val state: ReadState
        get() = when {
            finished -> ReadState.FINISHED
            progress > 0.0 -> ReadState.IN_PROGRESS
            else -> ReadState.NOT_STARTED
        }

    // Duration.inMinutes truncates toward zero; all durations here are positive.
    private val durationMinutes: Long get() = durationSeconds / 60

    /** Whole minutes divided by sixty, as the Dart rules read hours. */
    val durationHours: Double get() = durationMinutes / 60.0
}
