package com.example.configuration

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceUpdatePolicyTest {

    private fun sampleNode(name: String = "node") = ParsedNode(
        name = name,
        protocol = ProtocolType.VLESS,
        host = "example.com",
        port = 443,
        credential = "00000000-0000-0000-0000-000000000001",
        rawConfig = "sample"
    )

    private fun report(
        valid: List<ParsedNode> = listOf(sampleNode()),
        duplicates: Int = 0,
        anomaly: String? = null
    ) = ParseReport(
        detectedFormat = ConfigFormat.CLASH_YAML,
        extractedNodes = valid,
        validNodes = valid,
        invalidEntries = emptyList(),
        incompleteCount = 0,
        duplicateCount = duplicates,
        contentHash = "test-hash",
        anomalyWarning = anomaly
    )

    @Test
    fun acceptsOrdinaryValidRevision() {
        val result = SourceUpdatePolicy.evaluate(report(), previousValidCount = 12)
        assertTrue(result.accepted)
        assertNull(result.reason)
    }

    @Test
    fun rejectsEmptyOrFullyInvalidRevision() {
        val result = SourceUpdatePolicy.evaluate(
            report(valid = emptyList(), duplicates = 0),
            previousValidCount = 12
        )
        assertFalse(result.accepted)
        assertNotNull(result.reason)
        assertTrue(result.reason!!.contains("previous working configuration was preserved"))
    }

    @Test
    fun rejectsAnomalousRevisionAndPreservesPreviousState() {
        val result = SourceUpdatePolicy.evaluate(
            report(anomaly = "Sudden node drop detected"),
            previousValidCount = 20
        )
        assertFalse(result.accepted)
        assertTrue(result.reason!!.contains("Sudden node drop detected"))
    }

    @Test
    fun allowsExplicitRollbackToAnOlderButValidRevision() {
        val olderRevision = report(anomaly = "Sudden node drop detected")
        assertFalse(SourceUpdatePolicy.evaluate(olderRevision, previousValidCount = 20).accepted)
        assertTrue(
            SourceUpdatePolicy.evaluate(
                olderRevision,
                previousValidCount = 20,
                allowAnomalyOverride = true
            ).accepted
        )
    }

    @Test
    fun permitsAFeedWhoseNodesAreAlreadyPresentInOtherSources() {
        val result = SourceUpdatePolicy.evaluate(
            report(valid = emptyList(), duplicates = 5),
            previousValidCount = 5
        )
        assertTrue(result.accepted)
    }
}
