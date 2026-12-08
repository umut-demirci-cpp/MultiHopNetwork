package com.bil499.multihopnetwork.testing

import org.junit.Assert.*
import org.junit.Test

class DelayTest {
    @Test fun fixedDelay() {
        for (delay in listOf(0, 50, 100, 200)) repeat(5) { run ->
            val c = Condition(delay = delay)
            val experiment = NetworkConditionExperiment(c, 499 + run)
            val samples = experiment.run()
            assertTrue(samples.all { it.dataMs == 2L * delay && it.ackMs == 4L * delay })
            assertEquals(400, experiment.attempts)
            assertEquals(0, experiment.drops)
            report("delay", c, run, samples, experiment.attempts, experiment.drops)
        }
    }
}
