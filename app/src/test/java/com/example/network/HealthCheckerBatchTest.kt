package com.example.network

import com.example.storage.ServerEntity
import com.example.storage.ServerHealthDao
import com.example.storage.ServerHealthEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthCheckerBatchTest {

    private class RecordingDao : ServerHealthDao {
        val entries = mutableListOf<ServerHealthEntity>()

        override fun observeForServer(serverId: Long, limit: Int): Flow<List<ServerHealthEntity>> =
            flowOf(entries.filter { it.serverId == serverId }.take(limit))

        override suspend fun getRecentForServer(serverId: Long, limit: Int): List<ServerHealthEntity> =
            entries.filter { it.serverId == serverId }.take(limit)

        override fun observeRecentAll(limit: Int): Flow<List<ServerHealthEntity>> =
            flowOf(entries.take(limit))

        override suspend fun insert(entry: ServerHealthEntity): Long {
            entries.add(entry)
            return entries.size.toLong()
        }

        override suspend fun pruneOlderThan(olderThan: Long) {
            entries.removeAll { it.testedAt < olderThan }
        }
    }

    private fun server(id: Long) = ServerEntity(
        id = id,
        sourceId = 1,
        fingerprint = "fp-$id",
        name = "test-$id",
        protocol = "VLESS",
        host = "node$id.example.org",
        port = 443,
        encryptedRawConfig = "encrypted"
    )

    @Test
    fun batchUsesRequestedSampleCountAndTimeout() = runBlocking {
        val dao = RecordingDao()
        val observedTimeouts = mutableListOf<Int>()
        var calls = 0
        val checker = HealthChecker(dao) { _, _, timeout ->
            calls++
            observedTimeouts.add(timeout)
            HealthChecker.ProbeSample(success = true, rttMs = 25, dnsMs = 3)
        }

        val result = checker.probeBatch(
            servers = listOf(server(1), server(2)),
            maxConcurrency = 1,
            samples = 2,
            timeoutMs = 750
        )

        assertEquals(4, calls)
        assertEquals(listOf(750, 750, 750, 750), observedTimeouts)
        assertEquals(setOf(1L, 2L), result.keys)
        assertTrue(result.values.all { it.status == "HEALTHY" })
        assertEquals(2, dao.entries.size)
    }

    @Test
    fun udpNativeNodeIsNotMisclassifiedByTcpProbe() = runBlocking {
        val dao = RecordingDao()
        var tcpCalls = 0
        val checker = HealthChecker(dao) { _, _, _ ->
            tcpCalls++
            HealthChecker.ProbeSample(success = false, rttMs = null, error = "connection refused")
        }

        val udpNode = server(9).copy(protocol = "HYSTERIA2", network = "udp")
        val result = checker.probeServer(udpNode, samples = 2)

        assertEquals(0, tcpCalls)
        assertEquals("UNKNOWN", result.status)
        assertTrue(result.errorReason.orEmpty().contains("UDP-native"))
        assertTrue(dao.entries.isEmpty())
    }

    @Test
    fun batchClampsRequestedConcurrencyAndProbeTimeoutToSafeBounds() = runBlocking {
        val dao = RecordingDao()
        val observedTimeouts = mutableListOf<Int>()
        val checker = HealthChecker(dao) { _, _, timeout ->
            observedTimeouts.add(timeout)
            HealthChecker.ProbeSample(success = false, rttMs = null, error = "timeout")
        }

        checker.probeBatch(
            servers = listOf(server(1)),
            maxConcurrency = 99,
            samples = 1,
            timeoutMs = 99_999
        )

        assertEquals(listOf(10_000), observedTimeouts)
    }
}
