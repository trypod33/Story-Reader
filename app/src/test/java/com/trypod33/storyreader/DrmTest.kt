package com.trypod33.storyreader

import org.junit.Assert.assertEquals
import org.junit.Test

class DrmTest {
    private val data = "1337495400000000006A5AA1D4EAFF4E9FB37E23D68491D6F4".toByteArray(Charsets.US_ASCII)

    @Test fun digest() {
        val hex = Drm.sha256Digest(data).joinToString("") { String.format("%02X", it) }
        assertEquals("9E9009B8C0BC5CC29C197DA18E39C4618C7DF175AF8A1ACA008108302455C77D", hex)
    }

    @Test fun token1() = assertEquals(
        "0EF92AF1242567D1-9E9009B8C0BC5CC29C197DA18E39C4618C7DF175AF8A1ACA008108302455C77D",
        Drm.tokenV2(1730480400L))

    @Test fun token2() = assertEquals(
        "755C9A03AB1A328C-178A4AD5686F9D7444B68F0442BE40626185AACB8A734E504E30C303FF0DCB6A",
        Drm.tokenV2(1799000000L))

    @Test fun token3() = assertEquals(
        "5E9153719FADA922-14D2A75113EC5862E17303287DCDB197E3A671DF9FCC53C100D6B27928384B98",
        Drm.tokenV2(1000000000L))
}
