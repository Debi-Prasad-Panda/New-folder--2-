package com.luminatv.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NetworkExceptionsTest {

    @Test
    fun redactUrlSecrets_masksUserinfo_subpathXtream_andQueryParams() {
        val subpathXtream = redactUrlSecrets("https://panel.in/iptv/live/user123/pass456/99.m3u8")
        assertEquals("https://panel.in/iptv/live/***/***/99.m3u8", subpathXtream)
        assertFalse(subpathXtream.contains("user123"))
        assertFalse(subpathXtream.contains("pass456"))

        val rootXtream = redactUrlSecrets("https://panel.in/live/user123/pass456/99.m3u8")
        assertEquals("https://panel.in/live/***/***/99.m3u8", rootXtream)

        val userinfoUrl = redactUrlSecrets("https://user123:pass456@panel.in/feed?token=topsecret&mode=live")
        assertEquals("https://***:***@panel.in/feed?mode=live&token=***", userinfoUrl)
        assertFalse(userinfoUrl.contains("user123"))
        assertFalse(userinfoUrl.contains("pass456"))
        assertFalse(userinfoUrl.contains("topsecret"))

        val usernameOnlyUrl = redactUrlSecrets("https://user123@panel.in/feed")
        assertEquals("https://***@panel.in/feed", usernameOnlyUrl)

        val rtspFallback = redactUrlSecrets("rtsp://user123:pass456@panel.in/iptv/live/u1/p1/99.ts?api_key=k999")
        assertEquals("rtsp://***:***@panel.in/iptv/live/***/***/99.ts?api_key=***", rtspFallback)
    }
}
