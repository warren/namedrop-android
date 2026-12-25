package io.github.warren.namedrop.settings

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import io.github.warren.namedrop.airdrop.ReceivedCards
import io.github.warren.namedrop.mycard.VCard
import io.github.warren.namedrop.poster.Poster
import io.github.warren.namedrop.ui.smallPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** The received cards as [ReceivedScreen] lists them. Settings loads them, so the list is ready when it opens. */
object ReceivedList {
    class Row(val file: File, val name: String, val photo: ImageBitmap?, val hasPoster: Boolean)

    const val AVATAR_DP = 44

    private val _rows = MutableStateFlow<List<Row>?>(null)

    /** Newest first; null until first loaded. */
    val rows: StateFlow<List<Row>?> = _rows.asStateFlow()

    /** Reads the cards, unless the ones already here are still the ones kept. */
    suspend fun load(context: Context) = withContext(Dispatchers.IO) {
        val files = ReceivedCards.all(context)
        if (files == _rows.value?.map { it.file }) return@withContext
        val avatarPx = (AVATAR_DP * context.resources.displayMetrics.density).toInt()
        _rows.value = files.map { f ->
            val bytes = runCatching { f.readBytes() }.getOrNull()
            // Without its poster, most of a 4 MB card, there's little to read.
            val plain = bytes?.let(Poster::withoutPoster)
            val card = (plain ?: bytes)?.let { runCatching { VCard.read(it) }.getOrNull() }
            // Photos decoded here, small, so the list's first frame (mid-slide) stays cheap.
            Row(
                f, card?.fullName?.takeIf { it.isNotBlank() } ?: f.nameWithoutExtension.substringAfter('-'),
                card?.photo?.let { smallPhoto(it, avatarPx) }, hasPoster = plain != null,
            )
        }
    }

    fun clear(context: Context) {
        ReceivedCards.clear(context)
        _rows.value = emptyList()
    }
}
