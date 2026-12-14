package com.beingshahariar.gallery
import org.junit.Test
import org.junit.Assert.*
class GalleryRulesTest {
    @Test fun photoFilterMotionUsesActualEndpoints(){
        GalleryRules.photoFilters.forEachIndexed{a,from->GalleryRules.photoFilters.forEachIndexed{b,to->
            assertEquals(b.compareTo(a),GalleryRules.photoFilterDirection(from,to))
        }}
        assertEquals(0,GalleryRules.photoFilterDirection("Unknown","All"))
    }
    @Test fun photoFiltersKeepOutgoingAndIncomingMembershipSeparate(){
        assertTrue(GalleryRules.photoFilterMatches("All",false,true,false))
        assertFalse(GalleryRules.photoFilterMatches("All Photos",false,true,true))
        assertTrue(GalleryRules.photoFilterMatches("Screenshots",false,true,false))
        assertFalse(GalleryRules.photoFilterMatches("Screenshots",false,false,true))
        assertFalse(GalleryRules.photoFilterMatches("Screenshots",true,false,false))
        assertTrue(GalleryRules.photoFilterMatches("Videos",true,false,false))
        assertFalse(GalleryRules.photoFilterMatches("Favorites",false,true,true))
        assertTrue(GalleryRules.photoFilterMatches("Favorites",false,false,true))
    }
    @Test fun shareMimeSupportsMixedMedia(){
        assertEquals("image/*",GalleryRules.shareMime(listOf("image/jpeg","image/png")))
        assertEquals("video/*",GalleryRules.shareMime(listOf("video/mp4")))
        assertEquals("*/*",GalleryRules.shareMime(listOf("image/jpeg","video/mp4")))
        assertEquals("*/*",GalleryRules.shareMime(emptyList()))
    }
    @Test fun folderTrashHasSingleAction(){
        assertTrue(GalleryRules.collectionTrashDirect("folder:external_primary:DCIM/Camera"))
        assertTrue(GalleryRules.collectionTrashDirect("smart:Documents"))
        assertFalse(GalleryRules.collectionTrashDirect("favorites"))
        assertFalse(GalleryRules.collectionTrashDirect("custom:Trip"))
        assertFalse(GalleryRules.collectionTrashDirect("tag:Study"))
    }
    @Test fun nestedNavigationRetainsEveryParent(){
        val first=GalleryRules.pushRoute(emptyList(),"","", "Folder:Camera")
        assertTrue(first.isEmpty())
        val second=GalleryRules.pushRoute(first,"Folder:Camera","Folder:Camera","Search")
        val third=GalleryRules.pushRoute(second,"Search","Search","Trash")
        assertEquals(listOf("Folder:Camera","Search"),third)
        assertEquals("Search",third.last())
        assertEquals("Folder:Camera",third.dropLast(1).last())
        assertEquals(listOf("Screenshot Tags"),GalleryRules.pushRoute(emptyList(),"","Screenshot Tags","Tag:Study"))
        assertTrue(GalleryRules.pushRoute(emptyList(),"","Albums","All Media").isEmpty())
    }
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
