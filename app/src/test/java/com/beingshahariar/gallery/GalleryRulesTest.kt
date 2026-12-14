package com.beingshahariar.gallery
import org.junit.Test
import org.junit.Assert.*
class GalleryRulesTest {
    @Test fun layoutOverridesRemainIndependent(){
        val choices=mapOf("Albums" to "List","SnapKit" to "Compact","Folder:external_primary:DCIM/Camera" to "Cards")
        assertEquals("Grid",GalleryRules.layoutChoice("Grid",choices,"Photos"))
        assertEquals("List",GalleryRules.layoutChoice("Grid",choices,"Albums"))
        assertEquals("Compact",GalleryRules.layoutChoice("Cards",choices,"SnapKit"))
        assertEquals("Cards",GalleryRules.layoutChoice("List",choices,"Folder:external_primary:DCIM/Camera"))
        assertEquals("List",GalleryRules.layoutChoice("List",choices-"SnapKit","SnapKit"))
    }
    @Test fun tabDirectionUsesActualEndpoints() {
        GalleryRules.tabs.forEachIndexed{a,from->GalleryRules.tabs.forEachIndexed{b,to->assertEquals(b.compareTo(a),GalleryRules.tabDirection(from,to))}}
        assertNull(GalleryRules.tabDirection("Folder:Camera","Photos"))
        assertNull(GalleryRules.tabDirection("SnapKit","Private Vault"))
    }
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
    @Test fun visualLabelsAreUsedWithoutText() {
        assertEquals("Food & Drinks",GalleryRules.classify("",listOf(VisualLabel("Food",.94f))))
        assertEquals("Documents & Notes",GalleryRules.classify("",listOf(VisualLabel("Document",.90f))))
        assertEquals("People",GalleryRules.classify("",listOf(VisualLabel("Person",.92f))))
        assertNull(GalleryRules.classify("",listOf(VisualLabel("Food",.35f))))
        assertNull(GalleryRules.classify("",listOf(VisualLabel("Image",.99f))))
    }
    @Test fun recognizedTextCanOutweighGenericVisualLabel() {
        assertEquals("Computer Networking",GalleryRules.classify("Packet Tracer subnet router",listOf(VisualLabel("Screen",.93f))))
        assertEquals("Payments",GalleryRules.classify("Transaction ID amount paid receipt",emptyList()))
    }
    @Test fun documentFallbackIsConservative() {
        assertEquals("Text & Documents",GalleryRules.classify("alpha beta gamma\ndelta epsilon zeta\neta theta iota"))
        assertNull(GalleryRules.classify("alpha beta"))
    }
}
