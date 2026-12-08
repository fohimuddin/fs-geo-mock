package com.fsgeomock.provider.resolver

import com.fsgeomock.provider.model.ResolveResult
import com.fsgeomock.provider.model.ResolvedLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

class MapsLinkResolver(
    private val customClient: OkHttpClient? = null
) {

    private val httpClient: OkHttpClient by lazy { customClient ?: defaultClient() }

    suspend fun resolve(rawInput: String): ResolveResult = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return@withContext ResolveResult.Error(
                message = "Please paste a Google Maps link or share a place from Google Maps."
            )
        }

        // Allow direct "lat, lng" coordinate testing input
        parseDirectCoordinates(trimmed)?.let { direct ->
            return@withContext ResolveResult.Success(direct)
        }

        val initialUrl = extractFirstUrl(trimmed)
            ?: return@withContext ResolveResult.Error(
                message = "No valid URL found in the input.",
                details = "Paste a link such as https://maps.app.goo.gl/... or https://www.google.com/maps/..."
            )

        if (!isAllowedGoogleMapsUrl(initialUrl)) {
            return@withContext ResolveResult.Error(
                message = "Unsupported link domain.",
                details = "Only official Google Maps links (maps.app.goo.gl, goo.gl/maps, google.com/maps) are supported."
            )
        }

        // Fast path: full Google Maps URL already containing coordinates
        extractCoordinatesFromUrl(initialUrl)?.let { parsed ->
            return@withContext ResolveResult.Success(parsed)
        }

        // Follow HTTP redirects manually so every redirect hop is validated
        var currentUrl = initialUrl
        var finalHtmlBody: String? = null

        try {
            for (hop in 0 until MAX_REDIRECT_HOPS) {
                val parsedUri = URI(currentUrl)

                // Unwrap EU Google consent page redirect parameter when encountered
                if (parsedUri.host.equals("consent.google.com", ignoreCase = true)) {
                    val continueUrl = extractQueryParam(currentUrl, "continue")
                    if (!continueUrl.isNullOrBlank() && isAllowedGoogleMapsUrl(continueUrl)) {
                        currentUrl = continueUrl
                        extractCoordinatesFromUrl(currentUrl)?.let {
                            return@withContext ResolveResult.Success(it)
                        }
                        continue
                    }
                }

                val request = Request.Builder()
                    .url(currentUrl)
                    .get()
                    .header("User-Agent", MOBILE_USER_AGENT)
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .build()

                val shouldFollowRedirect = httpClient.newCall(request).execute().use { response ->
                    val statusCode = response.code
                    if (statusCode in 300..399) {
                        val locationHeader = response.header("Location")
                            ?: return@withContext ResolveResult.Error(
                                message = "Redirect response did not include a destination URL."
                            )

                        val nextUrl = response.request.url.resolve(locationHeader)?.toString()
                            ?: return@withContext ResolveResult.Error(
                                message = "Could not parse redirect destination URL."
                            )

                        if (!isAllowedGoogleMapsUrl(nextUrl)) {
                            return@withContext ResolveResult.Error(
                                message = "Redirect pointed outside supported Google Maps domains.",
                                details = nextUrl
                            )
                        }

                        currentUrl = nextUrl
                        extractCoordinatesFromUrl(currentUrl)?.let { parsed ->
                            return@withContext ResolveResult.Success(parsed)
                        }
                        true
                    } else if (response.isSuccessful) {
                        val contentType = response.header("Content-Type").orEmpty()
                        if (contentType.contains("text/html", ignoreCase = true)) {
                            // Read bounded HTML snippet in case coords only appear in meta/canonical tags
                            finalHtmlBody = response.peekBody(MAX_HTML_PEEK_BYTES).string()
                        }
                        false
                    } else {
                        return@withContext ResolveResult.Error(
                            message = "Google Maps returned HTTP $statusCode while expanding the link.",
                            details = currentUrl
                        )
                    }
                }
                if (!shouldFollowRedirect) break
            }
        } catch (e: IOException) {
            return@withContext ResolveResult.Error(
                message = "Network error while resolving short link.",
                details = e.localizedMessage ?: "Check your internet connection and try again."
            )
        } catch (e: Exception) {
            return@withContext ResolveResult.Error(
                message = "Unable to process the provided link.",
                details = e.localizedMessage
            )
        }

        // Try final URL one more time
        extractCoordinatesFromUrl(currentUrl)?.let { parsed ->
            return@withContext ResolveResult.Success(parsed)
        }

        // Fallback: inspect static-map meta image or canonical URL in HTML
        finalHtmlBody?.let { html ->
            extractCoordinatesFromHtml(html, currentUrl)?.let { parsed ->
                return@withContext ResolveResult.Success(parsed)
            }
        }

        ResolveResult.Error(
            message = "Could not find latitude and longitude in the resolved Google Maps link.",
            details = "Resolved URL: $currentUrl"
        )
    }

    internal fun extractFirstUrl(text: String): String? {
        val match = URL_REGEX.find(text)
        if (match != null) {
            return match.value.trimEnd(')', ',', '.', ';')
        }
        val trimmed = text.trim()
        if (trimmed.startsWith("maps.app.goo.gl/") ||
            trimmed.startsWith("goo.gl/maps/") ||
            trimmed.startsWith("www.google.com/maps") ||
            trimmed.startsWith("google.com/maps")
        ) {
            return "https://$trimmed"
        }
        return null
    }

    internal fun isAllowedGoogleMapsUrl(urlStr: String): Boolean {
        val httpUrl = urlStr.toHttpUrlOrNull() ?: return false
        if (httpUrl.scheme != "https" && httpUrl.scheme != "http") return false
        val host = httpUrl.host.lowercase()
        return host in ALLOWED_SHORT_HOSTS ||
            host == "consent.google.com" ||
            GOOGLE_DOMAIN_REGEX.matches(host)
    }

    internal fun parseDirectCoordinates(text: String): ResolvedLocation? {
        val match = DIRECT_COORD_REGEX.matchEntire(text.trim()) ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lng = match.groupValues[2].toDoubleOrNull() ?: return null
        if (!isValidCoordinate(lat, lng)) return null
        return ResolvedLocation(
            latitude = lat,
            longitude = lng,
            resolvedUrl = text.trim(),
            strategy = "Direct coordinate input"
        )
    }

    internal fun extractCoordinatesFromUrl(urlStr: String): ResolvedLocation? {
        val decoded = runCatching {
            URLDecoder.decode(urlStr, StandardCharsets.UTF_8.name())
        }.getOrDefault(urlStr)

        val placeLabel = extractPlaceLabel(urlStr)

        // 1. Exact pin data parameters: !3d<lat>!4d<lng> (highest precision for shared pins)
        val pinMatches = DATA_PIN_REGEX.findAll(decoded).toList()
        if (pinMatches.isNotEmpty()) {
            val lastMatch = pinMatches.last()
            val lat = lastMatch.groupValues[1].toDoubleOrNull()
            val lng = lastMatch.groupValues[2].toDoubleOrNull()
            if (lat != null && lng != null && isValidCoordinate(lat, lng)) {
                return ResolvedLocation(
                    latitude = lat,
                    longitude = lng,
                    resolvedUrl = urlStr,
                    strategy = "!3d / !4d data pin parameter",
                    label = placeLabel
                )
            }
        }

        // 2. Query parameters: q, query, ll, center, destination, daddr, sll
        val queryKeys = listOf("q", "query", "ll", "center", "destination", "daddr", "sll")
        for (key in queryKeys) {
            val value = extractQueryParam(urlStr, key) ?: continue
            val coordMatch = INLINE_COORD_REGEX.find(value) ?: continue
            val lat = coordMatch.groupValues[1].toDoubleOrNull()
            val lng = coordMatch.groupValues[2].toDoubleOrNull()
            if (lat != null && lng != null && isValidCoordinate(lat, lng)) {
                return ResolvedLocation(
                    latitude = lat,
                    longitude = lng,
                    resolvedUrl = urlStr,
                    strategy = "Query parameter ($key=lat,lng)",
                    label = placeLabel
                )
            }
        }

        // 3. Path segments: /maps/place/<lat>,<lng> or /maps/search/<lat>,<lng>
        val pathMatch = PATH_COORD_REGEX.find(decoded)
        if (pathMatch != null) {
            val lat = pathMatch.groupValues[1].toDoubleOrNull()
            val lng = pathMatch.groupValues[2].toDoubleOrNull()
            if (lat != null && lng != null && isValidCoordinate(lat, lng)) {
                return ResolvedLocation(
                    latitude = lat,
                    longitude = lng,
                    resolvedUrl = urlStr,
                    strategy = "Path coordinate segment",
                    label = placeLabel
                )
            }
        }

        // 4. Viewport or pin @lat,lng segment
        val atMatch = AT_COORD_REGEX.find(decoded)
        if (atMatch != null) {
            val lat = atMatch.groupValues[1].toDoubleOrNull()
            val lng = atMatch.groupValues[2].toDoubleOrNull()
            if (lat != null && lng != null && isValidCoordinate(lat, lng)) {
                return ResolvedLocation(
                    latitude = lat,
                    longitude = lng,
                    resolvedUrl = urlStr,
                    strategy = "@lat,lng URL segment",
                    label = placeLabel
                )
            }
        }

        return null
    }

    private fun extractCoordinatesFromHtml(html: String, resolvedUrl: String): ResolvedLocation? {
        val centerMatch = HTML_CENTER_REGEX.find(html)
        if (centerMatch != null) {
            val lat = centerMatch.groupValues[1].toDoubleOrNull()
            val lng = centerMatch.groupValues[2].toDoubleOrNull()
            if (lat != null && lng != null && isValidCoordinate(lat, lng)) {
                return ResolvedLocation(
                    latitude = lat,
                    longitude = lng,
                    resolvedUrl = resolvedUrl,
                    strategy = "Resolved page metadata (center)"
                )
            }
        }

        val canonicalMatch = CANONICAL_MAPS_URL_REGEX.find(html)
        if (canonicalMatch != null) {
            return extractCoordinatesFromUrl(canonicalMatch.value)
        }
        return null
    }

    private fun extractQueryParam(urlStr: String, key: String): String? {
        return urlStr.toHttpUrlOrNull()?.queryParameter(key)
    }

    private fun extractPlaceLabel(urlStr: String): String? {
        val path = urlStr.toHttpUrlOrNull()?.encodedPath ?: return null
        val placeMatch = PLACE_NAME_REGEX.find(path) ?: return null
        val decoded = runCatching {
            URLDecoder.decode(placeMatch.groupValues[1].replace('+', ' '), StandardCharsets.UTF_8.name())
        }.getOrNull()?.trim() ?: return null
        return if (DIRECT_COORD_REGEX.matches(decoded)) null else decoded
    }

    private fun isValidCoordinate(lat: Double, lng: Double): Boolean {
        return lat in -90.0..90.0 && lng in -180.0..180.0
    }

    companion object {
        private const val MAX_REDIRECT_HOPS = 10
        private const val MAX_HTML_PEEK_BYTES = 200_000L
        private const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"

        private val ALLOWED_SHORT_HOSTS = setOf("maps.app.goo.gl", "goo.gl", "g.co")
        private val GOOGLE_DOMAIN_REGEX = Regex("""^(www\.|maps\.)?google(\.[a-z]{2,3}){1,2}$""")
        private val URL_REGEX = Regex("""https?://[^\s<>"{}|\\^`\[\]]+""", RegexOption.IGNORE_CASE)
        private val DIRECT_COORD_REGEX = Regex("""^(-?\d{1,2}(?:\.\d+)?)\s*[,;\s]\s*(-?\d{1,3}(?:\.\d+)?)$""")
        private val INLINE_COORD_REGEX = Regex("""(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)""")
        private val DATA_PIN_REGEX = Regex("""!3d(-?\d{1,2}\.\d+)!4d(-?\d{1,3}\.\d+)""")
        private val PATH_COORD_REGEX = Regex("""/maps/(?:place|search)/(-?\d{1,2}\.\d+)\s*,\s*\+?(-?\d{1,3}\.\d+)""", RegexOption.IGNORE_CASE)
        private val AT_COORD_REGEX = Regex("""@(-?\d{1,2}\.\d+),(-?\d{1,3}\.\d+)""")
        private val HTML_CENTER_REGEX = Regex("""center=(-?\d{1,2}\.\d+)(?:%2C|,)(-?\d{1,3}\.\d+)""", RegexOption.IGNORE_CASE)
        private val CANONICAL_MAPS_URL_REGEX = Regex("""https://www\.google\.com/maps/[^"'<>\s]+""", RegexOption.IGNORE_CASE)
        private val PLACE_NAME_REGEX = Regex("""/maps/place/([^/]+)""", RegexOption.IGNORE_CASE)

        private fun buildResilientDns(): Dns {
            val bootstrapClient = OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .build()

            val googleDoh = DnsOverHttps.Builder()
                .client(bootstrapClient)
                .url("https://dns.google/dns-query".toHttpUrl())
                .bootstrapDnsHosts(
                    InetAddress.getByName("8.8.8.8"),
                    InetAddress.getByName("8.8.4.4")
                )
                .includeIPv6(true)
                .build()

            val cloudflareDoh = DnsOverHttps.Builder()
                .client(bootstrapClient)
                .url("https://cloudflare-dns.com/dns-query".toHttpUrl())
                .bootstrapDnsHosts(
                    InetAddress.getByName("1.1.1.1"),
                    InetAddress.getByName("1.0.0.1")
                )
                .includeIPv6(true)
                .build()

            return object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    return runCatching { googleDoh.lookup(hostname) }
                        .getOrNull()
                        ?.takeIf { it.isNotEmpty() }
                        ?: runCatching { cloudflareDoh.lookup(hostname) }
                            .getOrNull()
                            ?.takeIf { it.isNotEmpty() }
                        ?: Dns.SYSTEM.lookup(hostname)
                }
            }
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(buildResilientDns())
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }
}
