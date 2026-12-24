package io.github.warren.namedrop

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * The on-screen log, mirrored to logcat under the tag "NameDrop", in release builds too: never put
 * names, numbers or anything else from a card in it. Safe from any thread.
 */
object AppLog {
    private const val TAG = "NameDrop"
    private const val MAX_LINES = 80
    private val time = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun i(line: String) {
        Log.i(TAG, line)
        val stamped = "${LocalTime.now().format(time)}  $line"
        _lines.update { (it + stamped).takeLast(MAX_LINES) }
    }

    fun e(line: String, t: Throwable? = null) {
        Log.e(TAG, line, t)
        val stamped = "${LocalTime.now().format(time)}  ERROR $line${t?.let { ": $it" } ?: ""}"
        _lines.update { (it + stamped).takeLast(MAX_LINES) }
    }
}

/** Runs a cleanup step whose failure doesn't matter (closing something already closed, etc.). */
inline fun quietly(block: () -> Unit) {
    try {
        block()
    } catch (_: Exception) {
        // nothing to do
    }
}
