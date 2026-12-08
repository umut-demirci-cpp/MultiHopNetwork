package com.bil499.multihopnetwork.testing

import org.junit.Assert.*
import org.junit.Test

class JitterTest {
    @Test fun variableDelay() {
        for (jitter in listOf(0, 25, 50)) repeat(5) { run ->
            val c = Condition(delay = 100, jitter = jitter)
            val experiment = NetworkConditionExperiment(c, 499 + run)
            val samples = experiment.run()
            val data = samples.map { requireNotNull(it.dataMs) }
            val ack = samples.map { requireNotNull(it.ackMs) }
            assertTrue(data.all { it in (200L - 2*jitter)..(200L + 2*jitter) })
            assertTrue(ack.all { it in (400L - 4*jitter)..(400L + 4*jitter) })
            if (jitter > 0) assertTrue(data.distinct().size > 1)
            report("jitter", c, run, samples, experiment.attempts, experiment.drops)
        }
    }
}
