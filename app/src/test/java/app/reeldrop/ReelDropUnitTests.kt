package app.reeldrop

import app.reeldrop.data.PlatformDetector
import app.reeldrop.data.StorageRouter
import app.reeldrop.data.UrlResolver
import app.reeldrop.domain.model.MediaFormatters
import app.reeldrop.domain.model.SocialPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReelDropUnitTests {

    @Test
    fun detectsMajorSocialPlatformsAndSubtypes() {
        val cases = listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ" to (SocialPlatform.YOUTUBE to "Video"),
            "https://youtube.com/shorts/abc12345" to (SocialPlatform.YOUTUBE to "Short"),
            "https://youtu.be/abc12345" to (SocialPlatform.YOUTUBE to "Video"),
            "https://www.instagram.com/reel/C9xyz123/?igsh=abc" to (SocialPlatform.INSTAGRAM to "Reel"),
            "https://instagram.com/stories/someone/1234567890" to (SocialPlatform.INSTAGRAM to "Story"),
            "https://www.facebook.com/reel/123456789" to (SocialPlatform.FACEBOOK to "Reel"),
            "https://www.facebook.com/stories/123/456" to (SocialPlatform.FACEBOOK to "Story"),
            "https://fb.watch/xyz123/" to (SocialPlatform.FACEBOOK to "Watch Video"),
            "https://www.threads.net/@user/post/Cxyz" to (SocialPlatform.THREADS to "Threads Clip"),
            "https://www.threads.com/@user/post/Cxyz" to (SocialPlatform.THREADS to "Threads Clip"),
            "https://x.com/user/status/1234567890" to (SocialPlatform.X_TWITTER to "X Video"),
            "https://twitter.com/user/status/1234567890" to (SocialPlatform.X_TWITTER to "X Video"),
            "https://www.snapchat.com/spotlight/W7_edlX" to (SocialPlatform.SNAPCHAT to "Spotlight"),
            "https://story.snapchat.com/s/username" to (SocialPlatform.SNAPCHAT to "Story"),
            "https://vm.tiktok.com/ZM6abc123/" to (SocialPlatform.TIKTOK to "TikTok Video")
        )

        for ((url, expected) in cases) {
            val detected = PlatformDetector.detect(url)
            assertNotNull("Expected detection for $url", detected)
            assertEquals("Platform mismatch for $url", expected.first, detected!!.platform)
            assertEquals("Subtype mismatch for $url", expected.second, detected.contentTypeBadge)
        }
    }

    @Test
    fun extractsUrlFromSharedCaptionText() {
        val sharedText = "OMG look at this reel! https://www.instagram.com/reel/C123abc/?utm_source=ig_web_copy_link #reels"
        val detected = PlatformDetector.detect(sharedText)
        assertNotNull(detected)
        assertEquals(SocialPlatform.INSTAGRAM, detected!!.platform)
        assertEquals("https://www.instagram.com/reel/C123abc/?utm_source=ig_web_copy_link", detected.normalizedUrl)
    }

    @Test
    fun rejectsEmptyOrUnsafeSchemes() {
        assertNull(PlatformDetector.detect(""))
        assertNull(PlatformDetector.detect("   "))
        assertNull(PlatformDetector.detect("hello world without a link"))
        assertNull(PlatformDetector.detect("file:///sdcard/Download/video.mp4"))
        assertNull(PlatformDetector.detect("javascript:alert(1)"))
    }

    @Test
    fun detectsAuthRelatedErrors() {
        assertTrue(PlatformDetector.looksLikeAuthError("HTTP Error 403: Forbidden - login required"))
        assertTrue(PlatformDetector.looksLikeAuthError("This video is private. Sign in with cookies."))
        assertFalse(PlatformDetector.looksLikeAuthError("Network timed out after 20s"))
    }

    @Test
    fun formatsDurationBytesAndEtaCleanly() {
        assertEquals("00:45", MediaFormatters.formatDuration(45))
        assertEquals("03:05", MediaFormatters.formatDuration(185))
        assertEquals("1:02:05", MediaFormatters.formatDuration(3725))

        assertEquals("512 KB", MediaFormatters.formatBytes(512 * 1024))
        assertEquals("12.5 MB", MediaFormatters.formatBytes((12.5 * 1024 * 1024).toLong()))

        assertEquals("Calculating...", MediaFormatters.formatEta(-1))
        assertEquals("Almost done...", MediaFormatters.formatEta(0))
        assertEquals("18s left", MediaFormatters.formatEta(18))
        assertEquals("2m 05s left", MediaFormatters.formatEta(125))
    }

    @Test
    fun sanitizesUnsafeFilenameCharacters() {
        val sanitized = StorageRouter.sanitizeFileName("  My: Cool/Video* <2026>? | Reel.  ")
        assertFalse(sanitized.contains("/"))
        assertFalse(sanitized.contains(":"))
        assertFalse(sanitized.contains("*"))
        assertFalse(sanitized.contains("<"))
        assertFalse(sanitized.contains("|"))
    }

    @Test
    fun canonicalizesMobileAndRedirectUrls() {
        assertEquals(
            "https://www.facebook.com/reel/12345",
            UrlResolver.canonicalizeQuick("https://m.facebook.com/reel/12345?mibextid=abc&fbclid=xyz")
        )
        assertEquals(
            "https://www.threads.net/@user/post/C999",
            UrlResolver.canonicalizeQuick("https://www.threads.com/@user/post/C999?igshid=123")
        )
        assertEquals(
            "https://x.com/user/status/999",
            UrlResolver.canonicalizeQuick("https://vxtwitter.com/user/status/999?s=20")
        )
        assertEquals(
            "https://www.instagram.com/reel/C123/",
            UrlResolver.canonicalizeQuick("https://l.facebook.com/l.php?u=https%3A%2F%2Fwww.instagram.com%2Freel%2FC123%2F%3Figsh%3Dabc")
        )
        assertEquals(
            "https://www.facebook.com/reel/987654321/",
            UrlResolver.canonicalizeQuick("https://www.facebook.com/login/?next=https%3A%2F%2Fwww.facebook.com%2Freel%2F987654321%2F")
        )
    }

    @Test
    fun extractsDirectFacebookHtmlVideoMetadata() {
        val sampleHtml = """
            <html><head>
            <meta property="og:url" content="https://www.facebook.com/reel/1195289147628387" />
            <meta property="og:title" content="Amazing Reel Clip" />
            </head><body>
            <script>
            {"playable_duration_in_ms":14500,"browser_native_sd_url":"https:\/\/video.fbcdn.net\/sd.mp4?a=1\u0026b=2","browser_native_hd_url":"https:\/\/video.fbcdn.net\/hd.mp4?a=1\u0026b=2","preferred_thumbnail":{"image":{"uri":"https:\/\/scontent.fbcdn.net\/thumb.jpg"}}}
            </script></body></html>
        """.trimIndent()

        val canonical = UrlResolver.extractCanonicalVideoUrl(sampleHtml, SocialPlatform.FACEBOOK)
        assertEquals("https://www.facebook.com/reel/1195289147628387", canonical)

        val analysis = UrlResolver.buildDirectAnalysisFromHtml(
            html = sampleHtml,
            rawUrl = "https://www.facebook.com/share/r/test/",
            resolvedUrl = canonical!!,
            platform = SocialPlatform.FACEBOOK,
            contentTypeBadge = "Reel"
        )
        assertNotNull(analysis)
        assertEquals("Amazing Reel Clip", analysis!!.title)
        assertEquals(14L, analysis.durationSeconds)
        assertEquals("https://video.fbcdn.net/hd.mp4?a=1&b=2", analysis.directMediaUrl)
        assertEquals(2, analysis.videoOptions.size)
        assertEquals("https://scontent.fbcdn.net/thumb.jpg", analysis.thumbnailUrl)
    }
}
