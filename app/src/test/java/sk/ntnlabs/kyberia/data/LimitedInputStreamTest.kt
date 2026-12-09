package sk.ntnlabs.kyberia.data

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Test

class LimitedInputStreamTest {

    @Test
    fun readsUpToLimit() {
        val bytes = ByteArray(1000) { 7 }
        assertEquals(1000, LimitedInputStream(ByteArrayInputStream(bytes), 1000).readBytes().size)
    }

    @Test(expected = PageTooLargeException::class)
    fun longerInputFailsInsteadOfTruncating() {
        LimitedInputStream(ByteArrayInputStream(ByteArray(1001)), 1000).readBytes()
    }

    @Test(expected = PageTooLargeException::class)
    fun singleByteReadsAreCountedToo() {
        val stream = LimitedInputStream(ByteArrayInputStream(ByteArray(5)), 3)
        repeat(5) { stream.read() }
    }
}
