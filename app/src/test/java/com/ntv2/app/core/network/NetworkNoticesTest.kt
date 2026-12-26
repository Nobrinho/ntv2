package com.ntv2.app.core.network

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NetworkNoticesTest {
    private val network = MutableStateFlow(NetworkState())
    private val telegram = MutableStateFlow(true)
    private val seen = mutableListOf<ConnectionNotice?>()
    private val offline = NetworkState(connected = false, validated = false)

    private fun TestScope.collectNotices() {
        backgroundScope.launch { connectionNotices(network, telegram).collect { seen += it } }
        runCurrent()
    }

    private fun TestScope.after(ms: Long) { advanceTimeBy(ms); runCurrent() }

    @Test
    fun `queda avisa e a volta confirma e some`() = runTest {
        collectNotices()
        network.value = offline
        after(OFFLINE_DELAY_MS)
        network.value = NetworkState()
        after(RESTORED_MS)
        assertEquals(listOf(null, ConnectionNotice.Offline, ConnectionNotice.Restored, null), seen)
    }

    @Test
    fun `troca rapida de rede nao mostra nada`() = runTest {
        collectNotices()
        network.value = offline
        after(OFFLINE_DELAY_MS - 1)
        network.value = NetworkState(mobileData = true)
        after(60_000)
        assertTrue(seen.all { it == null })
    }

    @Test
    fun `wifi sem internet so avisa se o telegram tambem caiu`() = runTest {
        collectNotices()
        network.value = NetworkState(validated = false)
        after(60_000)
        assertTrue(seen.all { it == null })
        telegram.value = false
        after(OFFLINE_DELAY_MS)
        assertEquals(ConnectionNotice.Offline, seen.last())
    }

    @Test
    fun `dados moveis avisam ate o aceite, que vale nas proximas quedas do wifi`() = runTest {
        val gate = MobileDataGate(network)
        val warnings = mutableListOf<Boolean>()
        backgroundScope.launch { gate.warnings.collect { warnings += it } }
        runCurrent()
        assertFalse(gate.shouldWarn)
        network.value = NetworkState(mobileData = true); runCurrent()
        assertTrue(gate.shouldWarn)
        gate.accept(); runCurrent()
        network.value = NetworkState(); runCurrent()
        network.value = NetworkState(mobileData = true); runCurrent()
        assertFalse(gate.shouldWarn)
        assertEquals(listOf(false, true, false), warnings)
    }
}
