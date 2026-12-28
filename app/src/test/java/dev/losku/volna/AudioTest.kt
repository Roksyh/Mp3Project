package dev.losku.volna

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class AudioTest {
    @Test fun flatIsBitExact() {
        for (tone in listOf(Tone(true), Tone(false, profiles.getValue("Бас")))) {
            val filter = FilterBank(44100,2,tone)
            assertTrue(filter.bypass)
            for(sample in -32768..32767) assertEquals(sample.toShort(),filter.process(sample.toShort(),0))
        }
    }

    @Test fun everyBandAttenuatesItsCentreBySixDecibelsWithoutChannelLeakage() {
        frequencies.forEachIndexed { index, hz ->
            val filter = FilterBank(48000,2,Tone(true,List(5){ if(it==index) -6 else 0 }))
            var power = 0.0
            repeat(48000) {
                val x=(10000*sin(2*PI*hz*it/48000)).toInt().toShort()
                val y=filter.process(x,0).toDouble()
                assertEquals(0,filter.process(0,1).toInt())
                if (it>=24000) power+=y*y
            }
            assertEquals(-6.0,10*log10(power/24000/5e7),.1)
        }
    }

    @Test fun skipsBandsAboveNyquist() {
        assertTrue(FilterBank(16000,1,Tone(true,listOf(0,0,0,0,5))).bypass)
    }

    @Test fun timeFormatting() {
        assertEquals("0:00",clock(-1))
        assertEquals("59:59",clock(3599999))
        assertEquals("27:15:00",clock(98100000))
    }
}
