package com.beingshahariar.gallery
import org.junit.Test
import org.junit.Assert.*
class GalleryRulesTest {
    @Test fun lockTiming() {
        assertTrue(GalleryRules.shouldLock(true, 0, 0))
        assertFalse(GalleryRules.shouldLock(true, 9999, 10000))
        assertTrue(GalleryRules.shouldLock(true, 10000, 10000))
        assertFalse(GalleryRules.shouldLock(false, 60000, 0))
    }
    @Test fun conservativeClassification() {
        assertNull(GalleryRules.classify("hello"))
        assertNull(GalleryRules.classify("router"))
        assertEquals("Computer Networking", GalleryRules.classify("router subnet OSPF"))
    }
}
