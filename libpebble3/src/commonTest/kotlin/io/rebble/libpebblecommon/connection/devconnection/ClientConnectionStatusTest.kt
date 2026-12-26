package io.rebble.libpebblecommon.connection.devconnection

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClientConnectionStatusTest {
    @Test
    fun connectionRequiresANonzeroFirstByte() {
        assertFalse(decodeClientConnectionStatus(byteArrayOf()))
        assertFalse(decodeClientConnectionStatus(byteArrayOf(0)))
        assertFalse(decodeClientConnectionStatus(byteArrayOf(0, 1)))
        assertTrue(decodeClientConnectionStatus(byteArrayOf(1)))
        assertTrue(decodeClientConnectionStatus(byteArrayOf(0xFF.toByte())))
    }
}
