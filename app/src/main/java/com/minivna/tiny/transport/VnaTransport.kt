package com.minivna.tiny.transport

import kotlinx.coroutines.flow.SharedFlow

enum class WireLogDir {
    TX,
    RX,
    SYS,
    ERR,
}

data class WireLogEntry(
    val timestampMs: Long,
    val dir: WireLogDir,
    val bytes: Int,
    val text: String,
    val hex: String = "",
)

/**
 * Abstract byte-stream transport for miniVNA Tiny (USB OTG FTDI serial or wire-level simulator).
 * Implementations MUST enforce [com.minivna.tiny.protocol.TinyProtocol.assertPayloadSafe] inside [write].
 */
interface VnaTransport {
    val kind: String
    val isConnected: Boolean
    val logFlow: SharedFlow<WireLogEntry>

    suspend fun connect()

    suspend fun disconnect()

    suspend fun flushRx(quietMs: Long = 30L)

    suspend fun write(bytes: ByteArray)

    suspend fun readExact(
        numBytes: Int,
        timeoutMs: Long = 20_000L,
        onProgress: ((received: Int, total: Int) -> Unit)? = null,
    ): ByteArray

    suspend fun readLine(timeoutMs: Long = 20_000L): String
}
