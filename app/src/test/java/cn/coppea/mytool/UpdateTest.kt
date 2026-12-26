package cn.coppea.mytool

import cn.coppea.mytool.feature.update.AppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTest {

    @Test
    fun tagToBuildAndLocalBuildMatchCiFormula() {
        assertEquals(1, AppUpdater.tagToBuild("V1.01"))
        assertEquals(72, AppUpdater.tagToBuild("V1.72"))
        assertEquals(319, AppUpdater.tagToBuild("V4.19"))
        assertNull(AppUpdater.tagToBuild("1.72"))
        assertNull(AppUpdater.tagToBuild("V0.01"))
        assertNull(AppUpdater.tagToBuild("V1.5"))

        assertNull(AppUpdater.localBuild(1, "V1.00"))
        assertEquals(72, AppUpdater.localBuild(72, "V1.72"))
        assertNull(AppUpdater.localBuild(73, "V1.72"))
    }

    @Test
    fun parseTagFromLocationAcceptsOnlyExpectedRepoReleaseRedirects() {
        assertEquals(
            "V1.72",
            AppUpdater.parseTagFromLocation("https://github.com/coppea/MyTool/releases/tag/V1.72"),
        )
        assertEquals(
            "V1.73",
            AppUpdater.parseTagFromLocation("/coppea/MyTool/releases/tag/V1.73?ref=latest"),
        )
        assertNull(AppUpdater.parseTagFromLocation("https://github.com/coppea/MyTool/releases"))
        assertNull(AppUpdater.parseTagFromLocation("https://github.com/other/MyTool/releases/tag/V1.72"))
        assertNull(AppUpdater.parseTagFromLocation("https://evil.example.com/coppea/MyTool/releases/tag/V1.72"))
        assertNull(AppUpdater.parseTagFromLocation("https://github.com/coppea/MyTool/releases/tag/invalid"))
        assertNull(AppUpdater.parseTagFromLocation(null))
    }

    @Test
    fun downloadUrlForBuildsCanonicalAssetUrlAndRejectsInvalidTags() {
        assertEquals(
            "https://github.com/coppea/MyTool/releases/download/V1.72/mytool-V1.72.apk",
            AppUpdater.downloadUrlFor("V1.72"),
        )
        assertTrue(runCatching { AppUpdater.downloadUrlFor("../V1.72") }.isFailure)
        assertTrue(runCatching { AppUpdater.downloadUrlFor("V1.7") }.isFailure)
        assertTrue(runCatching { AppUpdater.downloadUrlFor("1.72") }.isFailure)
    }
}
