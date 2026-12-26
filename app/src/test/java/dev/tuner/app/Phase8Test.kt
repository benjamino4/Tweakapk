package dev.tuner.app

import dev.tuner.app.core.settings.AppSettingsRepository
import dev.tuner.app.navigation.TunerRoute
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Phase8Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun appSettingsRepositoryPersistsAllToggles() {
        val dir = tempFolder.newFolder("settings")
        val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }
        val repo = AppSettingsRepository(json = json, storageDir = dir)

        assertTrue(repo.settings.value.autoApplyProfiles)
        assertTrue(repo.settings.value.telemetryAutoPause)
        assertTrue(repo.settings.value.notificationsEnabled)
        assertTrue(repo.settings.value.hapticsEnabled)

        repo.setAutoApplyProfiles(false)
        repo.setTelemetryAutoPause(false)
        repo.setNotificationsEnabled(false)
        repo.setHapticsEnabled(false)

        val reloaded = AppSettingsRepository(json = json, storageDir = dir)
        assertFalse(reloaded.settings.value.autoApplyProfiles)
        assertFalse(reloaded.settings.value.telemetryAutoPause)
        assertFalse(reloaded.settings.value.notificationsEnabled)
        assertFalse(reloaded.settings.value.hapticsEnabled)
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun settingsRouteIdIsValidAndUnique() {
        val allRoutes = listOf(
            TunerRoute.Bootstrap.serializer(),
            TunerRoute.Tuner.serializer(),
            TunerRoute.Explorer.serializer(),
            TunerRoute.Curve.serializer(),
            TunerRoute.Shell.serializer(),
            TunerRoute.Telemetry.serializer(),
            TunerRoute.Profiles.serializer(),
            TunerRoute.AuditLog.serializer(),
            TunerRoute.Settings.serializer(),
        )
        val ids = allRoutes.map { it.descriptor.serialName.hashCode() }
        ids.forEach { id ->
            assertTrue("Route id $id must be in 1..0x00FFFFFF", id in 1..0x00FFFFFF)
        }
        assertEquals(allRoutes.size, ids.toSet().size)
    }
}
