package app.dumulbungkus.adblock

class BuiltinEmptyModeTest {
    @org.junit.Test fun builtinIkutSaklar() {
        org.junit.Assert.assertTrue(app.dumulbungkus.adblock.AdRules.emptyHit("pornhub.com", "https://pornhub.com/_xa/ads", builtin = true))
        org.junit.Assert.assertFalse(app.dumulbungkus.adblock.AdRules.emptyHit("pornhub.com", "https://pornhub.com/_xa/ads", builtin = false))
        org.junit.Assert.assertTrue(app.dumulbungkus.adblock.AdRules.emptyHit("a.example", "https://a.example/ads", builtin = false, user = mapOf("a.example" to listOf("/ads"))))
    }
}
