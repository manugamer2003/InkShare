package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class NewsNavigationTest {
    @Test fun originalSiteAndSortingRemainInside() {
        assertTrue(NewsNavigation.isInternal("https://illumineertales.com/?sort=rarity"))
        assertTrue(NewsNavigation.isInternal("https://www.illumineertales.com/#cards"))
    }
    @Test fun externalAndUnsafeNavigationCannotStayInside() {
        for (url in listOf("https://illumineertales.com.evil.test", "https://evil.test/illumineertales.com",
            "javascript:alert(1)", "file:///data/local", "http://illumineertales.com/",
            "https://illumineertales.com@evil.test/", "https://illumineertales.com:9999/")) {
            assertFalse(url, NewsNavigation.isInternal(url))
        }
    }
}
