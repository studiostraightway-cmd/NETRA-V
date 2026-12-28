package com.example.subscriptions

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.net.InetAddress

class SourceFetcherSecurityTest {

    private val fetcher = SourceFetcher()

    @Test
    fun acceptsOnlyCleanHttpsSubscriptionUrls() {
        assertNull(fetcher.validateUrl("https://raw.githubusercontent.com/example/nodes/main/config.yaml"))
        assertNotNull(fetcher.validateUrl("http://example.com/nodes.yaml"))
        assertNotNull(fetcher.validateUrl("https://user:password@example.com/nodes.yaml"))
        assertNotNull(fetcher.validateUrl("https://example.com/nodes.yaml#fragment"))
        assertNotNull(fetcher.validateUrl("https://localhost/nodes.yaml"))
        assertNotNull(fetcher.validateUrl("https://printer.local/nodes.yaml"))
        assertNotNull(fetcher.validateUrl("https://router.internal/nodes.yaml"))
    }

    @Test
    fun blocksPrivateLoopbackLinkLocalAndMetadataAddresses() {
        val blocked = listOf(
            "0.0.0.0",
            "10.0.0.1",
            "100.64.0.1",
            "127.0.0.1",
            "169.254.169.254",
            "172.16.0.1",
            "192.168.1.1",
            "192.0.2.1",
            "198.51.100.1",
            "203.0.113.1",
            "224.0.0.1",
            "240.0.0.1",
            "::",
            "::1",
            "fc00::1",
            "fe80::1",
            "2001:db8::1",
            "::ffff:127.0.0.1",
            "64:ff9b::a9fe:a9fe"
        )
        blocked.forEach { address ->
            assertTrue("$address must be blocked", fetcher.isBlockedAddress(InetAddress.getByName(address)))
        }
    }

    @Test
    fun permitsRepresentativePublicResolverAddresses() {
        val publicAddresses = listOf("1.1.1.1", "8.8.8.8", "2606:4700:4700::1111")
        publicAddresses.forEach { address ->
            assertFalse("$address should be allowed", fetcher.isBlockedAddress(InetAddress.getByName(address)))
        }
    }

    @Test
    fun rejectsOverlongUrl() {
        val url = "https://example.com/" + "a".repeat(2100)
        assertTrue(fetcher.validateUrl(url)?.contains("too long", ignoreCase = true) == true)
    }
    @Test
    fun rejectsPrivateDnsAnswerBeforeOpeningConnection() = runBlocking {
        val privateAddress = InetAddress.getByName("127.0.0.1")
        val guardedFetcher = SourceFetcher(
            dnsResolver = { arrayOf(privateAddress) }
        )

        val result = guardedFetcher.fetch("https://public.example/config.yaml")
        assertTrue(result is SourceFetcher.FetchResult.Failure)
        assertTrue((result as SourceFetcher.FetchResult.Failure).isSecurityRejection)
    }

    @Test
    fun rejectsMixedPublicAndPrivateDnsAnswers() = runBlocking {
        val guardedFetcher = SourceFetcher(
            dnsResolver = {
                arrayOf(
                    InetAddress.getByName("1.1.1.1"),
                    InetAddress.getByName("10.0.0.8")
                )
            }
        )

        val result = guardedFetcher.fetch("https://public.example/config.yaml")
        assertTrue(result is SourceFetcher.FetchResult.Failure)
        assertTrue((result as SourceFetcher.FetchResult.Failure).isSecurityRejection)
    }

    @Test
    fun rejectsInvalidFetcherLimits() {
        assertTrue(runCatching { SourceFetcher(maxBytes = 0) }.isFailure)
        assertTrue(runCatching { SourceFetcher(timeoutSeconds = 61) }.isFailure)
    }

}
