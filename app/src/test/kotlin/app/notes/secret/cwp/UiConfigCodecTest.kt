package app.notes.secret.cwp

import app.notes.secret.cwp.uiconfig.UiConfig
import app.notes.secret.cwp.uiconfig.UiConfigCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiConfigCodecTest {
    // Same file the admin panel and Cloud Functions use as the default design.
    private fun defaultJson() = javaClass.classLoader!!.getResource("default-ui-config.json")!!.readText()

    private fun ok(text: String) = UiConfigCodec.decode(text) as UiConfigCodec.Result.Ok
    private fun rejected(text: String) = UiConfigCodec.decode(text) as UiConfigCodec.Result.Rejected

    @Test fun sharedDefaultFileMatchesTheBuiltInDefaults() {
        assertEquals(UiConfig(), ok(defaultJson()).config)
    }

    @Test fun roundTripKeepsEverything() {
        val cfg = UiConfig()
        assertEquals(cfg, ok(UiConfigCodec.encode(cfg)).config)
    }

    @Test fun acceptsADifferentAccentColour() {
        val text = defaultJson().replace("\"primary\": \"#1B5FEA\"", "\"primary\": \"#FF5722\"")
        assertEquals("#FF5722", ok(text).config.theme.light.primary)
    }

    @Test fun refusesBadColoursRangesAndUnknownChoices() {
        assertTrue(rejected(defaultJson().replace("\"#1B5FEA\"", "\"blue\"")).reasons.isNotEmpty())
        assertTrue(rejected(defaultJson().replace("\"fontScale\": 1", "\"fontScale\": 5")).reasons.isNotEmpty())
        assertTrue(rejected(defaultJson().replace("\"masonry\"", "\"carousel\"")).reasons.isNotEmpty())
        assertTrue(rejected(defaultJson().replace("\"schemaVersion\": 1", "\"schemaVersion\": 2")).reasons.isNotEmpty())
    }

    @Test fun refusesBrokenOrEmptyInput() {
        assertTrue(rejected("").reasons.isNotEmpty())
        assertTrue(rejected("{not json").reasons.isNotEmpty())
        assertTrue(rejected("[]").reasons.isNotEmpty())
    }

    @Test fun homeTabCannotBeHiddenOrRemoved() {
        val hidden = UiConfig(navigation = UiConfig().navigation.copy(tabs = UiConfig().navigation.tabs.map { if (it.id == "home") it.copy(visible = false) else it }))
        assertTrue(UiConfigCodec.validate(hidden).isNotEmpty())
        val removed = UiConfig(navigation = UiConfig().navigation.copy(tabs = UiConfig().navigation.tabs.drop(1)))
        assertTrue(UiConfigCodec.validate(removed).isNotEmpty())
    }

    @Test fun bannerLinksMustBeHttps() {
        val base = UiConfig()
        val bad = base.copy(banners = listOf(app.notes.secret.cwp.uiconfig.BannerCfg("b1", "Hi", actionLabel = "Open", actionUrl = "javascript:alert(1)")))
        assertTrue(UiConfigCodec.validate(bad).isNotEmpty())
        val good = base.copy(banners = listOf(app.notes.secret.cwp.uiconfig.BannerCfg("b1", "Hi", actionLabel = "Open", actionUrl = "https://example.com/a")))
        assertTrue(UiConfigCodec.validate(good).isEmpty())
    }
}
