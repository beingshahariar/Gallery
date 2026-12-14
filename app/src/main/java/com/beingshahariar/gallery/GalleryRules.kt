package com.beingshahariar.gallery

object GalleryRules {
    val tabs = listOf("Photos", "Albums", "SnapKit", "Settings")
    val delays = listOf(0L, 10000L, 30000L, 60000L, 300000L, 900000L)
    fun shouldLock(enabled: Boolean, elapsed: Long, delay: Long) = enabled && elapsed >= delay
    fun classify(text: String): String? {
        val s = text.lowercase()
        val rules = linkedMapOf(
            "Computer Networking" to listOf("subnet","router","ospf","ip address"),
            "Travel Bookings" to listOf("boarding pass","flight number","booking reference"),
            "Payments" to listOf("payment","transaction","invoice","receipt"),
            "Study" to listOf("lecture","assignment","exam","chapter","university"),
            "Shopping" to listOf("shopping","cart","order","delivery"),
            "Conversations" to listOf("chat","message","reply","conversation")
        )
        return rules.entries.firstOrNull { (_, words) -> words.count { it in s } >= 2 }?.key
    }
}
