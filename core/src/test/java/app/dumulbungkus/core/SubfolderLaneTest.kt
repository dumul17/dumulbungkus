package app.dumulbungkus.core
class SubfolderLaneTest {
    @org.junit.Test fun pemetaan() {
        org.junit.Assert.assertNull(SubfolderLane.nama("direct"))
        org.junit.Assert.assertEquals("drive", SubfolderLane.nama("drive"))
        org.junit.Assert.assertEquals("terabox", SubfolderLane.nama("terabox"))
        org.junit.Assert.assertEquals("pixeldrain", SubfolderLane.nama("pixeldrain"))
        org.junit.Assert.assertNull(SubfolderLane.nama("lain"))
        for (id in DirectLaneSet.ids) org.junit.Assert.assertNull(SubfolderLane.nama(id))
    }
    @org.junit.Test fun jalurDanLane() {
        org.junit.Assert.assertEquals("drive", SubfolderLane.dari(listOf("drive", "drive")))
        org.junit.Assert.assertNull(SubfolderLane.dari(listOf("drive", "terabox")))
        org.junit.Assert.assertNull(SubfolderLane.dari(listOf("direct")))
        org.junit.Assert.assertNull(SubfolderLane.dari(emptyList()))
        org.junit.Assert.assertEquals("a/b.mp4", SubfolderLane.jalur(null, "a/b.mp4"))
        org.junit.Assert.assertEquals("terabox/a/b.mp4", SubfolderLane.jalur("terabox", "a/b.mp4"))
        org.junit.Assert.assertEquals("a/b.mp4", SubfolderLane.lepas("terabox", "terabox/a/b.mp4"))
        org.junit.Assert.assertEquals("b.mp4", SubfolderLane.lepas("terabox", "b.mp4"))
    }
}
