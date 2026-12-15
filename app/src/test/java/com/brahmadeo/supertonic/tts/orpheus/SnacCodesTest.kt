package com.brahmadeo.supertonic.tts.orpheus
import org.junit.Assert.assertArrayEquals
import org.junit.Test
class SnacCodesTest {
    @Test fun hierarchy() {
        val levels = SnacCodes.unpack(IntArray(14) { 128266 + it % 7 * 4096 + it })
        assertArrayEquals(longArrayOf(0,7), levels[0])
        assertArrayEquals(longArrayOf(1,4,8,11), levels[1])
        assertArrayEquals(longArrayOf(2,3,5,6,9,10,12,13), levels[2])
    }
    @Test(expected = IllegalArgumentException::class) fun invalidCode() {
        SnacCodes.unpack(IntArray(7) { 128266 })
    }
    @Test(expected = IllegalArgumentException::class) fun incompleteFrame() {
        SnacCodes.unpack(IntArray(6))
    }
}
