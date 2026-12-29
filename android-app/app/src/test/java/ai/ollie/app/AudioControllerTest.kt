package ai.ollie.app

import ai.ollie.app.AudioController.Owner
import org.junit.Assert.*
import org.junit.Test

class AudioControllerTest {
    @Test fun micAndScanCannotOverlapAndSpeechReleasesWake() {
        var now = 0L
        val c = AudioController { now }
        var stopped = 0
        assertTrue(c.acquire(Owner.WAKE) { stopped++ })
        assertTrue(c.acquire(Owner.MIC) { stopped++ })
        assertFalse(c.acquire(Owner.SCAN) {})
        assertTrue(c.acquire(Owner.REPLY) {})
        assertEquals(2, stopped)
        assertFalse(c.acquire(Owner.WAKE) {})
        c.release(Owner.REPLY)
        now = 649
        assertFalse(c.acquire(Owner.MIC) {})
        now++
        assertTrue(c.acquire(Owner.SCAN) { stopped++ })
        assertFalse(c.acquire(Owner.MIC) {})
        assertTrue(c.acquire(Owner.REPLY) {})
        c.release(Owner.SCAN)
        assertTrue(c.owns(Owner.REPLY))
        assertEquals(3, stopped)
    }
}
