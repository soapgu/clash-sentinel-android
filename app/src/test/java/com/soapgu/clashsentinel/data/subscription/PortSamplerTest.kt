package com.soapgu.clashsentinel.data.subscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortSamplerTest {

    @Test
    fun `returns all sorted distinct ports when count is within limit`() {
        val result = PortSampler.sample(listOf(9052, 9051, 9051, 8080), samplePortCount = 12, forcedSamplePort = 9051)
        assertEquals(listOf(8080, 9051, 9052), result)
    }

    @Test
    fun `samples evenly and forces inclusion of forcedSamplePort`() {
        val ports = (10001..10030).toList() + 10014
        val result = PortSampler.sample(ports, samplePortCount = 5, forcedSamplePort = 10014)
        assertEquals(5, result.size)
        assertTrue(10014 in result)
        assertEquals(result.sorted(), result)
    }
}
