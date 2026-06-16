package com.rokidrememberthis.phone.bluetooth

/**
 * Abstraction over "however bytes get from the glasses to the phone."
 * Production code implements this against android.bluetooth.BluetoothSocket
 * (follow-up plan, requires real hardware to validate). Tests use
 * LoopbackChannel.
 */
interface TransferChannel {
    suspend fun send(chunk: Chunk)
    suspend fun receive(): Chunk
}
