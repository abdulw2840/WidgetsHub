package com.widgetshub.app

import com.widgetshub.app.update.Updates
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpdatesTest {

    @Test
    fun versionComparisonHandlesLengthsAndPrefixes() {
        assertTrue(Updates.isNewer("2.1.1", "2.1.0"))
        assertTrue(Updates.isNewer("v2.2", "2.1.9"))
        assertTrue(Updates.isNewer("3.0.0", "2.9.9"))
        assertFalse(Updates.isNewer("2.1.0", "2.1.0"))
        assertFalse(Updates.isNewer("2.0.9", "2.1.0"))
        assertFalse(Updates.isNewer("2.1", "2.1.0"))
    }

    @Test
    fun releaseJsonPicksTheApkAndRejectsForeignLinks() {
        val json = JSONObject(
            """{"tag_name":"v2.2.0","html_url":"https://github.com/abdulw2840/WidgetsHub/releases/tag/v2.2.0",
            "body":"- Faster\n- Fixes",
            "assets":[{"name":"notes.txt","browser_download_url":"https://github.com/x/notes.txt","size":10},
            {"name":"WidgetsHub-v2.2.0-release.apk","browser_download_url":"https://github.com/abdulw2840/WidgetsHub/releases/download/v2.2.0/a.apk","size":6000000}]}""",
        )
        val r = Updates.parse(json)!!
        assertEquals("2.2.0", r.version)
        assertEquals(6_000_000L, r.apkSize)
        assertTrue(r.apkUrl!!.endsWith("a.apk"))

        val evil = JSONObject(
            """{"tag_name":"2.2.0","html_url":"https://evil.example/x",
            "assets":[{"name":"a.apk","browser_download_url":"https://evil.example/a.apk","size":1}]}""",
        )
        val e = Updates.parse(evil)!!
        assertNull(e.apkUrl)
        assertEquals(Updates.RELEASES_PAGE, e.page)
        assertNull(Updates.parse(JSONObject("""{"tag_name":"nightly"}""")))
    }

    @Test
    fun noteLinesStripMarkdownAndChecksum() {
        val lines = Updates.noteLines("## New\n- **Faster** widgets\n- See [docs](https://x.y)\nSHA-256: abc")
        assertEquals(listOf("New", "•  Faster widgets", "•  See docs"), lines)
    }
}
