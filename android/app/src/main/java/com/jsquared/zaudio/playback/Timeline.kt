package com.jsquared.zaudio.playback

import kotlin.math.max

data class TimelineTrack(
    val startMs: Long,
    val durationMs: Long,
)

data class TrackPosition(
    val mediaIndex: Int,
    val positionInTrackMs: Long,
    val globalPositionMs: Long,
)

data class SeekTarget(
    val mediaIndex: Int,
    val positionInTrackMs: Long,
    val globalPositionMs: Long,
)

class Timeline private constructor(
    private val starts: LongArray,
    private val durations: LongArray,
) {
    val size: Int get() = starts.size

    val durationMs: Long = run {
        if (starts.isEmpty()) 0L else max(starts.last() + durations.last(), durations.sum())
    }

    fun trackIndexForGlobal(globalPositionMs: Long): Int {
        if (starts.isEmpty()) return 0
        val target = globalPositionMs.coerceAtLeast(0L)
        var index = 0
        for (candidate in starts.indices) {
            if (starts[candidate] <= target) index = candidate else break
        }
        return index
    }

    fun positionForGlobal(globalPositionMs: Long): TrackPosition {
        if (starts.isEmpty()) return TrackPosition(0, 0L, globalPositionMs.coerceAtLeast(0L))
        val global = globalPositionMs.coerceIn(0L, durationMs)
        val index = trackIndexForGlobal(global)
        val position = (global - starts[index]).coerceIn(0L, durations[index])
        return TrackPosition(index, position, starts[index] + position)
    }

    fun globalPosition(mediaIndex: Int, positionInTrackMs: Long): Long {
        if (mediaIndex !in starts.indices) return positionInTrackMs.coerceAtLeast(0L)
        val position = positionInTrackMs.coerceIn(0L, durations[mediaIndex])
        return starts[mediaIndex] + position
    }

    fun seek(globalPositionMs: Long): SeekTarget {
        val position = positionForGlobal(globalPositionMs)
        return SeekTarget(
            mediaIndex = position.mediaIndex,
            positionInTrackMs = position.positionInTrackMs,
            globalPositionMs = position.globalPositionMs,
        )
    }

    fun trackDuration(mediaIndex: Int): Long =
        if (mediaIndex in durations.indices) durations[mediaIndex] else 0L

    companion object {
        val EMPTY = Timeline(LongArray(0), LongArray(0))

        fun fromStartOffsets(
            startOffsetsMs: List<Long>,
            durationsMs: List<Long>,
        ): Timeline {
            val count = max(startOffsetsMs.size, durationsMs.size)
            if (count == 0) return EMPTY
            val starts = LongArray(count)
            val durations = LongArray(count)
            var cumulative = 0L
            var useProvidedOffsets = startOffsetsMs.size == count &&
                startOffsetsMs.firstOrNull() == 0L &&
                startOffsetsMs.zipWithNext().all { (a, b) -> b > a }
            for (index in 0 until count) {
                val duration = durationsMs.getOrNull(index)?.coerceAtLeast(0L) ?: 0L
                durations[index] = duration
                val provided = startOffsetsMs.getOrNull(index)
                if (useProvidedOffsets && provided != null && provided >= cumulative) {
                    starts[index] = provided
                    cumulative = provided + duration
                } else {
                    if (provided == null || provided < 0L) useProvidedOffsets = false
                    starts[index] = cumulative
                    cumulative += duration
                }
            }
            if (!useProvidedOffsets) {
                var offset = 0L
                for (index in 0 until count) {
                    starts[index] = offset
                    offset += durations[index]
                }
            }
            return Timeline(starts, durations)
        }

        fun fromTracks(tracks: List<QueueTrack>): Timeline =
            fromStartOffsets(
                startOffsetsMs = tracks.map { it.startOffsetMs },
                durationsMs = tracks.map { it.durationMs },
            )
    }
}
