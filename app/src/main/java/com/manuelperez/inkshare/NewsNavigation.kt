package com.manuelperez.inkshare

import java.net.URI

object NewsNavigation {
    fun isInternal(url: String): Boolean = try {
        val uri = URI(url)
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.host?.lowercase(java.util.Locale.ROOT) in setOf("illumineertales.com", "www.illumineertales.com") &&
            uri.userInfo == null && (uri.port == -1 || uri.port == 443)
    } catch (_: Exception) { false }
}
