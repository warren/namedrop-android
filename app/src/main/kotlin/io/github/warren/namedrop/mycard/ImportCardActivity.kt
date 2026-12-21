package io.github.warren.namedrop.mycard

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import io.github.warren.namedrop.AppLog
import io.github.warren.namedrop.MainActivity
import io.github.warren.namedrop.R

/** Receives a contact shared from another app (as a .vcf) and makes it the user's card. No UI. */
class ImportCardActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val card = runCatching { read(intent)?.let(MyCard::fromVCard) }
            .onFailure { AppLog.e("couldn't read the shared card", it) }
            .getOrNull()
        if (card == null) {
            Toast.makeText(this, R.string.mycard_import_failed, Toast.LENGTH_LONG).show()
        } else {
            MyCard.save(this, card)
            AppLog.i("your card is now ${card.fullName}'s (shared in, ${card.vcard.size} B)")
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }

    private fun read(intent: Intent): ByteArray? {
        if (intent.action != Intent.ACTION_SEND) return null
        val uri = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        if (uri != null) {
            return contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readNBytes(MyCard.MAX_BYTES + 1)
                bytes.takeIf { it.size <= MyCard.MAX_BYTES }
            }
        }
        return intent.getStringExtra(Intent.EXTRA_TEXT)?.toByteArray()
    }
}
