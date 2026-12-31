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
}
