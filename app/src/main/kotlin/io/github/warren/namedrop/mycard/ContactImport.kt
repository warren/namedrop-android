package io.github.warren.namedrop.mycard

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import io.github.warren.namedrop.AppLog

/** Fills our card from Contacts: the owner's "Your info" card, or a contact picked in the system's picker. */
object ContactImport {
    /**
     * [contact] is the picker's result. The picker lets us read that contact's row, which gives its
     * lookup key; reading its vCard may also need READ_CONTACTS (a SecurityException says so).
     */
    fun read(context: Context, contact: Uri): ContactCard {
        val resolver = context.contentResolver
        val key = resolver.query(contact, arrayOf(ContactsContract.Contacts.LOOKUP_KEY), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: error("contact has no lookup key")
        return fromVCard(
            context,
            Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, Uri.encode(key)),
            Uri.withAppendedPath(contact, ContactsContract.Contacts.Photo.DISPLAY_PHOTO),
        )
    }

    /**
     * The phone's owner profile: Contacts' "Your info" card (on a Pixel, the Google account's name and
     * photo plus whatever the owner added). Null when there is none. Needs READ_CONTACTS.
     */
    fun readProfile(context: Context): ContactCard? {
        val resolver = context.contentResolver
        val exists = resolver.query(ContactsContract.Profile.CONTENT_URI, arrayOf(ContactsContract.Profile._ID), null, null, null)
            ?.use { it.moveToFirst() } == true
        if (!exists) return null
        return fromVCard(
            context,
            ContactsContract.Profile.CONTENT_VCARD_URI,
            Uri.withAppendedPath(ContactsContract.Profile.CONTENT_URI, ContactsContract.Contacts.Photo.DISPLAY_PHOTO),
        )
    }

    /**
     * The vCard carries only the contact's small thumbnail, so the photo comes from [displayPhoto]
     * (full size) when there is one and we may read it, else from the vCard.
     */
    private fun fromVCard(context: Context, vcard: Uri, displayPhoto: Uri): ContactCard {
        val resolver = context.contentResolver
        val bytes = resolver.openAssetFileDescriptor(vcard, "r")?.use { it.createInputStream().readBytes() }
            ?: error("no vCard")
        val card = VCard.read(bytes)
        val full = runCatching { resolver.openAssetFileDescriptor(displayPhoto, "r")?.use { it.createInputStream().readBytes() } }.getOrNull()
        val photo = full ?: card.photo
        AppLog.i(if (full != null) "contact photo: full size, ${full.size} B" else "contact photo: thumbnail only (${card.photo?.size ?: 0} B)")
        // Bring it to our square size.
        return card.copy(photo = photo?.let { runCatching { Photos.squareJpeg(it) }.getOrNull() })
    }
}
