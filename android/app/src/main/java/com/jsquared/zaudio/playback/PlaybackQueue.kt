package com.jsquared.zaudio.playback

data class PlaybackQueueState(
    val entries: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
) {
    val current: QueueEntry? get() = entries.getOrNull(currentIndex)
}

class PlaybackQueue(initial: PlaybackQueueState = PlaybackQueueState()) {
    var state: PlaybackQueueState = initial
        private set

    fun playFirst(entry: QueueEntry): PlaybackQueueState {
        val entries = state.entries.toMutableList()
        entries.removeAll { it.itemId == entry.itemId && it.episodeId == entry.episodeId }
        entries.add(0, entry)
        state = PlaybackQueueState(entries, 0)
        return state
    }

    fun replace(entry: QueueEntry): PlaybackQueueState {
        state = PlaybackQueueState(listOf(entry), 0)
        return state
    }

    fun restore(entries: List<QueueEntry>, currentIndex: Int): PlaybackQueueState {
        val safeIndex = if (entries.isEmpty()) -1 else currentIndex.coerceIn(0, entries.lastIndex)
        state = PlaybackQueueState(entries, safeIndex)
        return state
    }

    fun add(entry: QueueEntry): PlaybackQueueState {
        if (state.entries.any { it.itemId == entry.itemId && it.episodeId == entry.episodeId }) {
            return state
        }
        val entries = state.entries + entry
        val current = if (state.currentIndex < 0) entries.lastIndex else state.currentIndex
        state = state.copy(entries = entries, currentIndex = current)
        return state
    }

    fun playNext(entry: QueueEntry): PlaybackQueueState {
        val entries = state.entries.toMutableList()
        val insertAt = if (state.currentIndex < 0) 0 else state.currentIndex + 1
        val existing = entries.indexOfFirst {
            it.itemId == entry.itemId && it.episodeId == entry.episodeId
        }
        if (existing >= 0) {
            entries.removeAt(existing)
            val adjustedInsert = if (existing < insertAt) insertAt - 1 else insertAt
            entries.add(adjustedInsert.coerceIn(0, entries.size), entry)
        } else {
            entries.add(insertAt.coerceIn(0, entries.size), entry)
        }
        val current = when {
            state.currentIndex < 0 -> 0
            existing >= 0 && existing <= state.currentIndex -> state.currentIndex
            else -> state.currentIndex
        }
        state = state.copy(entries = entries, currentIndex = current.coerceAtMost(entries.lastIndex))
        return state
    }

    fun playIndex(index: Int): PlaybackQueueState? {
        if (index !in state.entries.indices) return null
        state = state.copy(currentIndex = index)
        return state
    }

    fun updateCurrent(entry: QueueEntry): PlaybackQueueState {
        val entries = state.entries.toMutableList()
        if (state.currentIndex in entries.indices) {
            entries[state.currentIndex] = entry
        } else {
            entries.add(entry)
        }
        state = state.copy(
            entries = entries,
            currentIndex = state.currentIndex.takeIf { it in entries.indices } ?: entries.lastIndex,
        )
        return state
    }

    fun removeAt(index: Int): PlaybackQueueState? {
        if (index !in state.entries.indices) return null
        val entries = state.entries.toMutableList().also { it.removeAt(index) }
        val current = when {
            entries.isEmpty() -> -1
            state.currentIndex < 0 -> -1
            state.currentIndex == index -> index.coerceAtMost(entries.lastIndex)
            state.currentIndex > index -> state.currentIndex - 1
            else -> state.currentIndex
        }
        state = PlaybackQueueState(entries, current)
        return state
    }

    fun move(fromIndex: Int, toIndex: Int): PlaybackQueueState? {
        if (fromIndex !in state.entries.indices || toIndex !in state.entries.indices) return null
        if (fromIndex == toIndex) return state
        val entries = state.entries.toMutableList()
        val entry = entries.removeAt(fromIndex)
        entries.add(toIndex, entry)
        val current = when (state.currentIndex) {
            fromIndex -> toIndex
            in (fromIndex + 1)..toIndex -> state.currentIndex - 1
            in toIndex until fromIndex -> state.currentIndex + 1
            else -> state.currentIndex
        }
        state = state.copy(entries = entries, currentIndex = current)
        return state
    }

    fun clear(keepCurrent: Boolean): PlaybackQueueState {
        state = if (keepCurrent) {
            val current = state.current
            if (current == null) PlaybackQueueState() else PlaybackQueueState(listOf(current), 0)
        } else {
            PlaybackQueueState()
        }
        return state
    }

    fun nextIndex(): Int? = (state.currentIndex + 1).takeIf { it in state.entries.indices }

    fun advance(): Int? {
        val next = nextIndex() ?: return null
        state = state.copy(currentIndex = next)
        return next
    }
}
