package io.github.warren.namedrop.airdrop

import android.util.Log
import tech.kwik.core.log.BaseLogger
import java.nio.ByteBuffer

/** Kwik's log, to logcat under "Kwik" (warnings and connection-level info only). */
class KwikLog : BaseLogger() {
    init {
        logWarning(true)
        logInfo(true)
    }

    override fun log(message: String) {
        Log.i(TAG, message)
    }

    override fun log(message: String, ex: Throwable) {
        Log.w(TAG, message, ex)
    }

    override fun logWithHexDump(message: String, data: ByteArray, length: Int) = log(message)

    override fun logWithHexDump(message: String, data: ByteBuffer, offset: Int, length: Int) = log(message)

    private companion object {
        const val TAG = "Kwik"
    }
}
