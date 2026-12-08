package com.aiyu.findex.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbDiscoveryTest {
    @Test fun slash24SkipsNetworkBroadcastAndSelf() {
        val hosts = SmbDiscovery.subnetHosts("192.168.1.20", 24)
        assertEquals(253, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
        assertTrue("192.168.1.20" !in hosts)
    }

    @Test fun widerSubnetIsCutToOwn24() {
        val hosts = SmbDiscovery.subnetHosts("10.0.5.7", 16)
        assertEquals(253, hosts.size)
        assertTrue(hosts.all { it.startsWith("10.0.5.") })
    }

    @Test fun narrowSubnet() {
        assertEquals(listOf("10.0.0.1", "10.0.0.3", "10.0.0.4", "10.0.0.5", "10.0.0.6"), SmbDiscovery.subnetHosts("10.0.0.2", 29))
        assertEquals(emptyList<String>(), SmbDiscovery.subnetHosts("10.0.0.2", 32))
        assertEquals(emptyList<String>(), SmbDiscovery.subnetHosts("bad", 24))
    }
}
