package app.reeldrop

import app.reeldrop.data.HttpClientProvider
import app.reeldrop.data.NewPipeEngine
import app.reeldrop.data.PlatformDetector
import app.reeldrop.data.PlatformExtractors
import app.reeldrop.data.StorageRouter
import app.reeldrop.data.UrlResolver
import app.reeldrop.domain.model.MediaFormatters
import app.reeldrop.domain.model.SocialPlatform
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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

    @Test
    fun detectsSnapchatShortAndStoryLinks() {
        val shortSnap = PlatformDetector.detect("https://t.snapchat.com/AbCdEf12")
        assertNotNull(shortSnap)
        assertEquals(SocialPlatform.SNAPCHAT, shortSnap!!.platform)

        val userSpot = PlatformDetector.detect("https://www.snapchat.com/@creator/spotlight/W7_EDlXWTBiXAEEniNoMPwAAYeHh3ZnR0bW9xAaE6-l9s?share_id=123")
        assertNotNull(userSpot)
        assertEquals(SocialPlatform.SNAPCHAT, userSpot!!.platform)
        assertEquals("Spotlight", userSpot.contentTypeBadge)

        val story = PlatformDetector.detect("https://story.snapchat.com/s/testStory123")
        assertNotNull(story)
        assertEquals(SocialPlatform.SNAPCHAT, story!!.platform)
        assertEquals("Story", story.contentTypeBadge)
    }

    @Test
    fun extractsSnapchatSpotlightJsonLdAndIsoDuration() {
        val targetId = "W7_EDlXWTBiXAEEniNoMPwAAYeHh3ZnR0bW9xAaE6-l9sAaE6-l9MAAAAAQ"
        val sampleHtml = """
            <html><head>
            <meta property="og:title" content="Creator on Snapchat"/>
            <script type="application/ld+json">
            {"@context":"https://schema.org","@type":"BreadcrumbList"}
            </script>
            <script type="application/ld+json">
            {
              "@context":"https://schema.org",
              "@type":"VideoObject",
              "url":"https://www.snapchat.com/@demo/spotlight/$targetId",
              "name":"Night Walk Spotlight",
              "thumbnailUrl":"https://bolt-gcdn.sc-cdn.net/u/abc.256.IRZXSOY?uc=46",
              "contentUrl":"https://bolt-gcdn.sc-cdn.net/u/abc.27.IRZXSOY?mo=123&uc=46",
              "duration":"PT1M5.4S",
              "width":720,
              "height":1280,
              "creator":{"@type":"Person","name":"Demo Creator","alternateName":"demo"}
            }
            </script>
            </head><body></body></html>
        """.trimIndent()

        val detected = PlatformDetector.detect("https://www.snapchat.com/spotlight/$targetId")!!
        val analysis = PlatformExtractors.parseSnapchatHtml(
            html = sampleHtml,
            rawUrl = detected.normalizedUrl,
            resolvedUrl = detected.normalizedUrl,
            detected = detected
        )
        assertNotNull(analysis)
        assertEquals("Night Walk Spotlight", analysis!!.title)
        assertEquals("Demo Creator", analysis.uploader)
        assertEquals(65L, analysis.durationSeconds)
        assertEquals("https://bolt-gcdn.sc-cdn.net/u/abc.27.IRZXSOY?mo=123&uc=46", analysis.directMediaUrl)
        assertEquals(1280, analysis.videoOptions.first().height)
        assertEquals("1080p", analysis.videoOptions.first().badge)
    }

    @Test
    fun parsesFxTwitterAndTikWmPayloads() {
        val fxJson = """
            {
              "code": 200,
              "tweet": {
                "url": "https://x.com/demo/status/123456",
                "text": "Rocket Launch Clip",
                "author": { "name": "Space Demo" },
                "media": {
                  "all": [{
                    "type": "video",
                    "duration": 29.6,
                    "height": 1080,
                    "thumbnail_url": "https://pbs.twimg.com/thumb.jpg",
                    "variants": [
                      { "url": "https://video.twimg.com/vid/1280x720/a.mp4", "bitrate": 2176000, "content_type": "video/mp4" },
                      { "url": "https://video.twimg.com/vid/1920x1080/b.mp4", "bitrate": 10368000, "content_type": "video/mp4" },
                      { "url": "https://video.twimg.com/pl/c.m3u8", "bitrate": 0, "content_type": "application/x-mpegURL" }
                    ]
                  }]
                }
              }
            }
        """.trimIndent()
        val xDetected = PlatformDetector.detect("https://x.com/demo/status/123456")!!
        val xParsed = PlatformExtractors.parseFxTwitterJson(fxJson, xDetected.normalizedUrl, xDetected.normalizedUrl, xDetected)
        assertNotNull(xParsed)
        assertEquals("Rocket Launch Clip", xParsed!!.title)
        assertEquals("Space Demo", xParsed.uploader)
        assertEquals(29L, xParsed.durationSeconds)
        assertEquals("https://video.twimg.com/vid/1920x1080/b.mp4", xParsed.directMediaUrl)
        assertEquals(2, xParsed.videoOptions.size)

        val tikWmJson = """
            {
              "code": 0,
              "data": {
                "title": "Dance Clip",
                "duration": 24,
                "hdplay": "https://cdn.tiktok.com/hd.mp4",
                "play": "https://cdn.tiktok.com/sd.mp4",
                "hd_size": 3360445,
                "size": 1500000,
                "music": "https://cdn.tiktok.com/audio.mp3",
                "cover": "https://cdn.tiktok.com/cover.jpg",
                "author": { "nickname": "Creator" }
              }
            }
        """.trimIndent()
        val ttDetected = PlatformDetector.detect("https://www.tiktok.com/@creator/video/7106594312292453675")!!
        val ttParsed = PlatformExtractors.parseTikWmResponse(tikWmJson, ttDetected.normalizedUrl, ttDetected.normalizedUrl, ttDetected)
        assertNotNull(ttParsed)
        assertEquals("Dance Clip", ttParsed!!.title)
        assertEquals("https://cdn.tiktok.com/hd.mp4", ttParsed.directMediaUrl)
        assertEquals("https://cdn.tiktok.com/audio.mp3", ttParsed.directAudioUrl)
        assertEquals(24L, ttParsed.durationSeconds)
    }

    @Test
    fun checksFastHostMatchingAndParallelRace() = runBlocking {
        assertTrue(NewPipeEngine.supportsUrl("https://www.youtube.com/watch?v=abc", SocialPlatform.YOUTUBE))
        assertTrue(NewPipeEngine.supportsUrl("https://soundcloud.com/artist/track", SocialPlatform.SOUNDCLOUD))
        assertFalse(NewPipeEngine.supportsUrl("https://www.snapchat.com/spotlight/123", SocialPlatform.SNAPCHAT))
        assertFalse(NewPipeEngine.supportsUrl("https://www.instagram.com/reel/abc/", SocialPlatform.INSTAGRAM))

        val startMs = System.currentTimeMillis()
        val winner = HttpClientProvider.raceFirstNonNull(
            listOf(
                { delay(1200); "slow" },
                { delay(30); "fast" }
            )
        )
        val elapsedMs = System.currentTimeMillis() - startMs
        assertEquals("fast", winner)
        assertTrue("Expected fast winner to cancel slow task (< 700ms), took ${elapsedMs}ms", elapsedMs < 700L)
    }

    @Test
    fun parsesVxTwitterFallbackPayload() {
        val vxJson = """
            {
              "text": "Sample X Video",
              "tweetURL": "https://x.com/demo/status/987654",
              "user_name": "Demo User",
              "media_extended": [
                {
                  "type": "video",
                  "url": "https://video.twimg.com/ext_tw_video/123/pu/vid/720x1280/clip.mp4",
                  "thumbnail_url": "https://pbs.twimg.com/media/thumb.jpg",
                  "duration_millis": 15200
                }
              ]
            }
        """.trimIndent()
        val detected = PlatformDetector.detect("https://x.com/demo/status/987654")!!
        val parsed = PlatformExtractors.parseVxTwitterJson(vxJson, detected.normalizedUrl, detected.normalizedUrl, detected)
        assertNotNull(parsed)
        assertEquals("Sample X Video", parsed!!.title)
        assertEquals("Demo User", parsed.uploader)
        assertEquals(15L, parsed.durationSeconds)
        assertEquals(720, parsed.videoOptions.first().height)
        assertEquals("https://video.twimg.com/ext_tw_video/123/pu/vid/720x1280/clip.mp4", parsed.directMediaUrl)
    }
}
