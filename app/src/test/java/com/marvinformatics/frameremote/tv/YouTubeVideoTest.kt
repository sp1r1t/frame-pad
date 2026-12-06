package com.marvinformatics.frameremote.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeVideoTest {
    private val id = "dQw4w9WgXcQ"

    @Test
    fun readsTheShapesYouTubeShares() {
        listOf(
            "https://www.youtube.com/watch?v=$id",
            "https://m.youtube.com/watch?feature=share&v=$id",
            "https://music.youtube.com/watch?v=$id",
            "https://youtu.be/$id?si=abc",
            "https://youtube.com/shorts/$id",
            "https://www.youtube.com/live/$id?si=abc",
        ).forEach { assertEquals(it, YouTubeVideo(id), YouTubeVideo.parse(it)) }
    }

    @Test
    fun keepsTheStartTime() {
        assertEquals(90, YouTubeVideo.parse("https://youtu.be/$id?t=90")?.startSeconds)
        assertEquals(90, YouTubeVideo.parse("https://youtube.com/watch?v=$id&t=1m30s")?.startSeconds)
    }

    @Test
    fun ignoresEverythingElse() {
        listOf(
            "https://www.youtube.com/@somechannel",
            "https://www.youtube.com/watch?v=short",
            "https://example.com/watch?v=$id",
            "https://youtube.com.example.com/watch?v=$id",
            "not a link",
        ).forEach { assertNull(it, YouTubeVideo.parse(it)) }
    }
}

class LoungeRepliesTest {
    @Test
    fun readsTheTvAndYouTubeReplies() {
        assertEquals("abc123", LoungeReplies.screenId("<additionalData><screenId>abc123</screenId></additionalData>"))
        assertNull(LoungeReplies.screenId("<additionalData><theme>cl</theme></additionalData>"))
        assertEquals("tok", LoungeReplies.loungeToken("""{"screens":[{"screenId":"a","loungeToken":"tok"}]}"""))
        val bind = "267\n[[0,[\"c\",\"SID1\",\"\",8]\n]\n,[1,[\"S\",\"GS2\"]\n]\n]"
        assertEquals("SID1", LoungeReplies.sessionId(bind))
        assertEquals("GS2", LoungeReplies.gsessionId(bind))
    }
}
