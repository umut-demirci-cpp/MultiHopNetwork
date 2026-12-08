package com.bil499.multihopnetwork.testing

import org.junit.Assert.*
import org.junit.Test
import com.bil499.multihopnetwork.forwarding.DeliveryStatus

class PacketLossTest {
    @Test fun randomPacketLoss() {
        for (loss in listOf(0.0, .05, .10, .20)) repeat(5) { run ->
            val c = Condition(loss = loss)
            val experiment = NetworkConditionExperiment(c, 499 + run)
            val samples = experiment.run()
            assertTrue(samples.all { it.ackMs == null || it.dataMs != null })
            assertTrue(samples.all { (it.ackMs != null) == (it.status == DeliveryStatus.DELIVERED) })
            if (loss == 0.0) assertTrue(samples.all { it.ackMs != null })
            report("loss", c, run, samples, experiment.attempts, experiment.drops)
        }
    }
}
