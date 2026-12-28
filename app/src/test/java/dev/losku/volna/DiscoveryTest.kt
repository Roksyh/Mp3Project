package dev.losku.volna

import org.junit.Test
import org.junit.Assert.*
import kotlin.random.Random

class DiscoveryTest {
    @Test fun matchingWithOffsetAndNoise() {
        val random=Random(12)
        val audio=DoubleArray(80000) { random.nextDouble(-10000.0,10000.0) }
        fun extract(start:Int, end:Int, noise:Double):IntArray {
            val p=SpectralPrint()
            for(i in start until end) p.sample(audio[i]+random.nextDouble()*noise,8000)
            return p.prints.toIntArray()
        }
        val song=extract(0,audio.size,0.0)
        val model=Codebook()
        model.train(song)
        val probe=extract(8090,64090,300.0)
        assertTrue(model.score(song,probe)>.56)
        assertEquals(0.0,model.score(song,IntArray(70)),0.0)
        assertTrue(model.score(song,IntArray(70) {random.nextInt(Int.MAX_VALUE)})<.56)
    }
}
