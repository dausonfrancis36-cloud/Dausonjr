package com.example.domain.photo

import com.example.domain.model.PhotoEditState

/**
 * Lightweight, non-destructive undo/redo history storing immutable [PhotoEditState] snapshots
 * instead of full-resolution bitmaps.
 */
class PhotoEditHistory(
    initialState: PhotoEditState = PhotoEditState(),
    private val maxEntries: Int = 50,
) {
    private val undoStack = ArrayDeque<PhotoEditState>()
    private val redoStack = ArrayDeque<PhotoEditState>()

    var currentState: PhotoEditState = initialState
        private set

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    val undoCount: Int
        get() = undoStack.size

    val redoCount: Int
        get() = redoStack.size

    fun resetWithSource(state: PhotoEditState) {
        undoStack.clear()
        redoStack.clear()
        currentState = state
    }

    fun record(newState: PhotoEditState) {
        if (newState == currentState) return
        undoStack.addLast(currentState)
        while (undoStack.size > maxEntries) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        currentState = newState
    }

    fun undo(): PhotoEditState? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(currentState)
        currentState = undoStack.removeLast()
        return currentState
    }

    fun redo(): PhotoEditState? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(currentState)
        currentState = redoStack.removeLast()
        return currentState
    }

    fun resetAdjustments(): PhotoEditState? {
        val reset = currentState.resetEditsPreservingSource()
        if (reset == currentState) return null
        record(reset)
        return reset
    }
}
