package com.fsgeomock.provider

import com.fsgeomock.provider.resolver.MapsLinkResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapsLinkResolverTest {

    private val resolver = MapsLinkResolver()

    @Test
    fun extractsExactPinCoordinatesOverViewport() {
        val url = "https://www.google.com/maps/place/Tokyo+Tower/@35.6585805,139.742858,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d35.6585805!4d139.7454329!16zL20vMDFxZ2s"
        val parsed = resolver.extractCoordinatesFromUrl(url)
        assertNotNull(parsed)
        assertEquals(35.6585805, parsed!!.latitude, 0.00001)
        assertEquals(139.7454329, parsed.longitude, 0.00001)
        assertEquals("Tokyo Tower", parsed.label)
    }

    @Test
    fun extractsAtSegmentWhenDataPinIsAbsent() {
        val url = "https://www.google.com/maps/@37.4220936,-122.083922,16z"
        val parsed = resolver.extractCoordinatesFromUrl(url)
        assertNotNull(parsed)
        assertEquals(37.4220936, parsed!!.latitude, 0.00001)
        assertEquals(-122.083922, parsed.longitude, 0.00001)
    }

    @Test
    fun extractsQueryParameterCoordinates() {
        val url = "https://maps.google.com/?q=48.8583701,2.2944813"
        val parsed = resolver.extractCoordinatesFromUrl(url)
        assertNotNull(parsed)
        assertEquals(48.8583701, parsed!!.latitude, 0.00001)
        assertEquals(2.2944813, parsed.longitude, 0.00001)
    }

    @Test
    fun extractsUrlFromGoogleMapsShareSheetText() {
        val shareText = "Golden Gate Bridge\nhttps://maps.app.goo.gl/ExampleShortId"
        val url = resolver.extractFirstUrl(shareText)
        assertEquals("https://maps.app.goo.gl/ExampleShortId", url)
    }

    @Test
    fun rejectsNonGoogleHostsAndOutOfRangeCoords() {
        assertFalse(resolver.isAllowedGoogleMapsUrl("https://evil.example.com/maps/@10.0,10.0"))
        assertTrue(resolver.isAllowedGoogleMapsUrl("https://maps.app.goo.gl/abc123"))
        assertNull(resolver.extractCoordinatesFromUrl("https://www.google.com/maps/@95.1234,200.5678,15z"))
    }
}
