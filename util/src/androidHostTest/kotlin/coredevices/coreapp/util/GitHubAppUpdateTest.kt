package coredevices.coreapp.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class GitHubAppUpdateTest {
    private val asset = GitHubAppAsset("app.apk", "", "", 2)

    @Test
    fun incompleteLookupCannotConfirmNoUpdates() {
        assertFailsWith<IllegalStateException> { latestAppAsset(listOf(null, null)) }
        assertFailsWith<IllegalStateException> { latestAppAsset(listOf(null, emptyList())) }
        assertFailsWith<IllegalStateException> { latestAppAsset(listOf(emptyList(), null)) }
    }

    @Test
    fun successfulLookupsAndFallbackUpdates() {
        assertNull(latestAppAsset(listOf(emptyList(), emptyList())))
        assertEquals(asset, latestAppAsset(listOf(null, listOf(asset))))
        assertEquals(asset, latestAppAsset(listOf(listOf(asset.copy(revision = 1)), listOf(asset))))
    }
}
