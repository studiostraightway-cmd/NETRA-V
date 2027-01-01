package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.configuration.ConfigRepository
import com.example.security.SecureStorage
import com.example.security.SecureStoragePort
import com.example.subscriptions.DefaultSources
import com.example.storage.AppSettingsEntity
import com.example.storage.BackupManager
import com.example.storage.YaldaDatabase
import com.example.ui.MainViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Base64
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class YaldaRobolectricTest {

    /**
     * Test-only reversible encoding fixture. It is never wired into AppContainer or APK
     * production code; production continues to use Android Keystore AES-256-GCM.
     */
    private class TestSecureStorage : SecureStoragePort {
        override fun encrypt(plaintext: String): String {
            if (plaintext.isEmpty()) return ""
            val encoded = Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))
            return "test_enc:$encoded"
        }

        override fun decrypt(stored: String): String {
            if (stored.isEmpty()) return ""
            if (!isEncryptedValue(stored)) return stored
            val encoded = stored.removePrefix("test_enc:")
            return String(Base64.getDecoder().decode(encoded), Charsets.UTF_8)
        }

        override fun isEncryptedValue(stored: String): Boolean = stored.startsWith("test_enc:")
    }

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: YaldaDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, YaldaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun configRepository_ingestsDeduplicatesAndRollsBackRevisions() = runBlocking {
        val secure = TestSecureStorage()
        val repo = ConfigRepository(db, secure)
        val srcId = repo.addSource("Primary Sub", "Test", "CLIPBOARD", "")

        val v1 = """
            vless://123e4567-e89b-12d3-a456-426614174000@de1.example.org:443#DE%20One
            trojan://pass1@nl1.example.org:443#NL%20One
        """.trimIndent()
        val r1 = repo.ingestRawConfig(srcId, v1)
        assertEquals(2, r1.validNodes.size)

        val v2 = "vless://123e4567-e89b-12d3-a456-426614174000@de1.example.org:443#DE%20One"
        val r2 = repo.ingestRawConfig(srcId, v2)
        assertEquals(1, r2.validNodes.size)
        assertEquals(1, repo.getAllServers().size)

        val revisions = db.configurationDao().getBySource(srcId)
        assertEquals(2, revisions.size)
        val older = revisions.minBy { it.version }

        val rollbackReport = repo.rollbackToRevision(srcId, older.id)
        assertEquals(2, rollbackReport?.validNodes?.size)
        assertEquals(2, repo.getAllServers().size)
    }

    @Test
    fun backupManager_exportsAndRestoresAtomicallyWithoutSecrets() = runBlocking {
        val bm = BackupManager(db, TestSecureStorage())
        db.appSettingsDao().upsert(AppSettingsEntity(languageCode = "en", themeMode = "LIGHT", weightLatency = 40f))
        val json = bm.exportBackupJson(includeSecrets = false)
        assertTrue(json.contains("NETRAVPN"))

        // Reset settings and restore
        db.appSettingsDao().upsert(AppSettingsEntity(languageCode = "fa", themeMode = "DARK", weightLatency = 10f))
        val res = bm.restoreFromJson(json)
        assertTrue(res.success)
        assertEquals("en", db.appSettingsDao().getSettings()?.languageCode)
        assertEquals("LIGHT", db.appSettingsDao().getSettings()?.themeMode)

        // Legacy YaldaVPN backups must remain restorable
        val legacyJson = json.replace("\"NETRAVPN\"", "\"YaldaVPN\"")
        assertTrue(bm.restoreFromJson(legacyJson).success)
    }

    @Test
    fun appNavigation_switchesTabsAndRendersKeyControls() {
        val app = ApplicationProvider.getApplicationContext<YaldaApplication>()
        val vm = MainViewModel(app.container)

        composeRule.setContent {
            YaldaVpnApp(vm)
        }
        composeRule.waitForIdle()

        // Dashboard renders connect orb
        composeRule.onNodeWithTag("connect_orb_button").assertIsDisplayed()

        // Navigate to Servers
        composeRule.onNodeWithTag("nav_servers").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("probe_all_button").assertIsDisplayed()

        // Navigate to Sources
        composeRule.onNodeWithTag("nav_sources").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("add_url_source_button").assertIsDisplayed()
        composeRule.onNodeWithTag("sources_add_fab").assertIsDisplayed()

        // Navigate to Diagnostics
        composeRule.onNodeWithTag("nav_diagnostics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("run_diagnostics_button").assertIsDisplayed()

        // Navigate to Settings & switch to English LTR
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("socks_port_input").assertIsDisplayed()
        composeRule.onNodeWithTag("lang_chip_en").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("theme_chip_light").assertExists()

        // Navigate back to Dashboard, open dedicated Reports screen, then Help Guide
        composeRule.onNodeWithTag("nav_dashboard").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_reports_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_csv_button").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_dashboard").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_help_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("help_restore_presets_button").assertIsDisplayed()
    }

    @Test
    fun defaultSources_seedsEveryPresetOnceWithoutDuplicates() = runBlocking {
        val repo = ConfigRepository(db, TestSecureStorage())
        val firstAdded = repo.ensureDefaultSourcesIfEmpty()
        assertEquals(DefaultSources.presets.size, firstAdded)

        // Calling again must not duplicate any preset URL
        val secondAdded = repo.restoreDefaultSources()
        assertEquals(0, secondAdded)

        val urls = repo.getAllSources().map { it.url }.toSet()
        assertTrue(urls.contains("https://raw.githubusercontent.com/zhuhaiuk/free-nodes/main/clash_config.yaml"))
        assertTrue(urls.contains("https://raw.githubusercontent.com/lemonnova/free-clash-nodes/main/clash.yaml"))
        assertTrue(urls.contains("https://raw.githubusercontent.com/passionsu-su/free-nodes/main/clash/cn.yaml"))
        assertTrue(urls.contains("https://radarhub.top/clash.yaml"))
        assertTrue(urls.contains("https://radarhub.top/by-source/leon406-subcrawler.txt"))
        assertTrue(urls.contains("https://raw.githubusercontent.com/Au1rxx/free-vpn-subscriptions/main/output/clash.yaml"))
        assertTrue(urls.contains("https://raw.githubusercontent.com/Komeiji6/Clash-config/main/cmfa-merged-config.yaml"))
    }

    @Test
    fun backupManager_persistsProxyPorts() = runBlocking {
        val bm = BackupManager(db, SecureStorage(context))
        db.appSettingsDao().upsert(AppSettingsEntity(socksPort = 1089, httpPort = 8089))
        val json = bm.exportBackupJson(includeSecrets = false)
        db.appSettingsDao().upsert(AppSettingsEntity(socksPort = 1080, httpPort = 8080))
        val res = bm.restoreFromJson(json)
        assertTrue(res.success)
        assertEquals(1089, db.appSettingsDao().getSettings()?.socksPort)
        assertEquals(8089, db.appSettingsDao().getSettings()?.httpPort)
    }
}
