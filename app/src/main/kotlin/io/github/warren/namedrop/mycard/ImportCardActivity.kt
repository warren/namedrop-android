package io.github.warren.namedrop.mycard

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import io.github.warren.namedrop.AppLog
import io.github.warren.namedrop.MainActivity
import io.github.warren.namedrop.R
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.thread

/**
 * Receives a contact shared from another app (as a .vcf) and makes it the user's card. No UI. A
 * calling card, which Google Contacts sends along, becomes the poster; without one the poster stays.
 */
class ImportCardActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bytes = runCatching { read(intent) }.onFailure { AppLog.e("couldn't read the shared card", it) }.getOrNull()
        val card = bytes?.let { runCatching { card(it) }.onFailure { e -> AppLog.e("couldn't read the shared card", e) }.getOrNull() }
        if (card == null) {
            Toast.makeText(this, R.string.mycard_import_failed, Toast.LENGTH_LONG).show()
        } else {
            MyCard.save(this, card)
            val callingCard = VCard.callingCard(bytes)
            AppLog.i("your card was replaced (shared in, ${bytes.size} B, calling card ${callingCard?.size ?: 0} B)")
            if (callingCard != null) makePoster(callingCard)
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }

    private fun card(bytes: ByteArray): ContactCard? = VCard.read(bytes).takeIf { it.isComplete }?.let { card ->
        val photo = card.photo
        if (photo != null && photo.size > BIG_PHOTO) card.copy(photo = runCatching { Photos.squareJpeg(photo) }.getOrNull()) else card
    }

    /** Takes about 2 s, so it carries on after this activity is gone. */
    private fun makePoster(image: ByteArray) {
        val app = applicationContext
        thread(name = "import-poster") {
            runCatching { runBlocking { MyPoster.make(app, image) } }
                .onSuccess { MyPoster.save(app, it); AppLog.i("poster set from the calling card (${it.lines.length} B)") }
                .onFailure { AppLog.e("couldn't make a poster of the calling card", it) }
        }
    }

    private fun read(intent: Intent): ByteArray? {
        if (intent.action != Intent.ACTION_SEND) return null
        val uri = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        if (uri != null) {
            return contentResolver.openInputStream(uri)?.use { input ->
                input.readNBytes(MAX_SHARED + 1).takeIf { it.size <= MAX_SHARED }
            }
        }
        return intent.getStringExtra(Intent.EXTRA_TEXT)?.toByteArray()
    }

    private companion object {
        /** Room for a photo and a full-screen calling card. */
        const val MAX_SHARED = 16 * 1024 * 1024
        const val BIG_PHOTO = 512 * 1024
    }
}
