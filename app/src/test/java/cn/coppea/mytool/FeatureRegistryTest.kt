package cn.coppea.mytool.core.registry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureRegistryTest {

    @Test
    fun allFeatureIdsAreRegisteredWithUniqueMetadata() {
        val keys = FeatureRegistry.all.map { it.id.key }
        assertEquals(FeatureId.entries.size, keys.size)
        assertEquals(keys.size, keys.toSet().size)
        for (id in FeatureId.entries) {
            val descriptor = FeatureRegistry.byKey(id.key)
            assertNotNull("Missing descriptor for ${id.key}", descriptor)
            assertTrue(descriptor!!.title.isNotBlank())
            assertTrue(descriptor.subtitle.isNotBlank())
            assertTrue(descriptor.iconName.isNotBlank())
            assertTrue(descriptor.defaultSpan in FeatureRegistry.MIN_SPAN..FeatureRegistry.MAX_SPAN)
        }
    }

    @Test
    fun resolveOrderReturnsDefaultForEmptySavedList() {
        val resolved = FeatureRegistry.resolveOrder(emptyList())
        assertEquals(FeatureRegistry.all.map { it.id }, resolved.map { it.id })
    }

    @Test
    fun resolveOrderHonorsSavedSequenceAndHealsInvalidOrMissingEntries() {
        val saved = listOf("bili", "unknown_removed", "mail", "bili")
        val resolved = FeatureRegistry.resolveOrder(saved).map { it.id.key }

        assertEquals(FeatureRegistry.all.size, resolved.size)
        assertEquals(listOf("bili", "mail"), resolved.take(2))
        assertTrue(resolved.toSet() == FeatureId.entries.map { it.key }.toSet())
    }

    @Test
    fun resolveSpansAppliesDefaultsClampsBoundsAndDropsUnknownKeys() {
        val defaults = FeatureRegistry.resolveSpans(emptyMap())
        assertEquals(2, defaults[FeatureId.SUBS.key])
        assertEquals(1, defaults[FeatureId.BILI.key])
        assertEquals(FeatureId.entries.size, defaults.size)

        val saved = mapOf(
            FeatureId.SUBS.key to 9,
            FeatureId.BILI.key to 0,
            FeatureId.GIST.key to 2,
            "removed_tool" to 2,
        )
        val resolved = FeatureRegistry.resolveSpans(saved)
        assertEquals(FeatureId.entries.size, resolved.size)
        assertEquals(FeatureRegistry.MAX_SPAN, resolved[FeatureId.SUBS.key])
        assertEquals(FeatureRegistry.MIN_SPAN, resolved[FeatureId.BILI.key])
        assertEquals(2, resolved[FeatureId.GIST.key])
        assertEquals(1, resolved[FeatureId.MAIL.key])
    }
}
