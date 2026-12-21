package io.github.warren.namedrop.identity

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import java.io.File

/** Loads the identity from app-private storage, creating it on first run. */
object IdentityStore {
    private const val TAG = "NameDrop"
    private const val FILE = "identity.properties"

    fun loadOrCreate(context: Context): Identity {
        val file = AtomicFile(File(context.filesDir, FILE))
        if (file.baseFile.exists()) {
            runCatching { file.openRead().use { Identity.fromProperties(java.util.Properties().apply { load(it) }) } }
                .onSuccess { return it }
                .onFailure { Log.e(TAG, "identity file unreadable, making a new one", it) }
        }
        val identity = Identity.generate()
        val out = file.startWrite()
        try {
            identity.toProperties().store(out, null)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
        Log.i(TAG, "new identity created (ed25519=${identity.hasEd25519})")
        return identity
    }
}
