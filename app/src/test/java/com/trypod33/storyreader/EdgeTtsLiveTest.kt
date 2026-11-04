package com.trypod33.storyreader

import org.junit.Assert.assertTrue
import org.junit.Test

// Live end-to-end check of the Kotlin Edge client against the real endpoint.
// Run explicitly (gradlew testDebugUnitTest --tests "*EdgeTtsLiveTest*"); needs internet.
class EdgeTtsLiveTest {
    @Test
    fun synthesizesAudioAndWordTimings() {
        val r = EdgeTts.synthesize("The crew checked the hull twice before departure.", "en-US-AvaNeural", 60_000L)
        assertTrue("mp3 too small: ${r.mp3.size}", r.mp3.size > 2000)
        assertTrue("no word timings: ${r.words.size}", r.words.isNotEmpty())
        val last = r.words.last()
        assertTrue("word timing beyond text: ${last.charEnd}", last.charEnd <= 50)
        r.mp3[0] == 'I'.code.toByte()
    }
}
