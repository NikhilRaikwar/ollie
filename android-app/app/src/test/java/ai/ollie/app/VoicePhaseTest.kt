package ai.ollie.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VoicePhaseTest {
    @Test fun wavHasMono16kHeader() {
        val pcm = byteArrayOf(1, 2, 3, 4)
        val wav = VoiceCapture.wav(pcm)
        val header = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals(16000, header.getInt(24))
        assertEquals(1, header.getShort(22).toInt())
        assertArrayEquals(pcm, wav.copyOfRange(44, wav.size))
    }

    @Test fun recognizesLanguageStyle() {
        assertEquals("hi-IN" to "casual_hinglish", LocalIntentRouter.languageStyle("Gmail kholo", "en-IN"))
        assertEquals("ta-IN" to "polite_regional", LocalIntentRouter.languageStyle("Gmail திற", "ta-IN"))
    }
}
