package com.mitansh.sidea.data.library

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.mitansh.sidea.core.SOURCE_SPOKEN_AUDIO
import com.mitansh.sidea.core.Track
import com.mitansh.sidea.data.youtube.CatalogCard
import com.mitansh.sidea.data.youtube.CatalogKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal class SpokenAudio(context: Context) {
    private val links = context.getSharedPreferences("spoken-audio", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS)
        .dns { publicAddresses(it) }.followSslRedirects(false).build()

    suspend fun browse(kind: CatalogKind, query: String): List<CatalogCard> = withContext(Dispatchers.IO) {
        if (kind == CatalogKind.PODCAST) {
            val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
                .addQueryParameter("media", "podcast").addQueryParameter("entity", "podcast")
                .addQueryParameter("limit", "24").addQueryParameter("term", query.ifBlank { "science" }).build()
            objects(JSONObject(read(url).toString(Charsets.UTF_8)).optJSONArray("results")).mapNotNull { row ->
                val feed = https(row.optString("feedUrl")) ?: return@mapNotNull null
                val title = row.optString("collectionName").ifBlank { return@mapNotNull null }
                CatalogCard(kind, feed.toString(), title, null, row.optString("artistName"))
            }.distinctBy { it.url }
        } else {
            val builder = BOOKS.newBuilder().addQueryParameter("format", "json").addQueryParameter("limit", "64")
                .addQueryParameter("sort_order", "desc").addQueryParameter("coverart", "1")
            if (query.isNotBlank()) builder.addQueryParameter("title", query)
            books(builder.build()).mapNotNull { row ->
                if (row.optLong("totaltimesecs") <= 0L || row.optInt("num_sections") <= 0) return@mapNotNull null
                val id = row.optString("id").takeIf { it.matches(Regex("[0-9]{1,10}")) } ?: return@mapNotNull null
                val authors = objects(row.optJSONArray("authors")).joinToString(", ") {
                    (it.optString("first_name") + " " + it.optString("last_name")).trim()
                }
                CatalogCard(kind, BOOKS.newBuilder().addQueryParameter("id", id).build().toString(),
                    row.optString("title"), https(row.optString("coverart_jpg"))?.toString(), authors)
            }.take(24)
        }
    }

    suspend fun tracks(card: CatalogCard): List<Track> = withContext(Dispatchers.IO) {
        val url = https(card.url) ?: return@withContext emptyList()
        val rows = if (card.kind == CatalogKind.PODCAST) episodes(read(url)) else {
            require(url.host == BOOKS.host && url.encodedPath == BOOKS.encodedPath)
            val lookup = url.newBuilder().addQueryParameter("format", "json").addQueryParameter("extended", "1").build()
            val book = books(lookup).firstOrNull() ?: return@withContext emptyList()
            val chapters = objects(book.optJSONArray("sections")).mapNotNull {
                val link = bookAudioUrl(it.optString("listen_url")) ?: return@mapNotNull null
                SpokenTrack(it.optString("title"), link, it.optLong("playtime") * 1_000L)
            }
            chapters.ifEmpty {
                val feed = bookAudioUrl(book.optString("url_rss"))
                if (feed == null || feed.host !in setOf("librivox.org", "www.librivox.org")) emptyList()
                else episodes(read(feed), ::bookAudioUrl).asReversed()
            }
        }
        val editor = links.edit()
        val tracks = rows.take(120).mapNotNull { row ->
            if (row.title.isBlank()) return@mapNotNull null
            val id = MessageDigest.getInstance("SHA-256").digest(row.url.toString().toByteArray()).joinToString("") { "%02x".format(it) }
            editor.putString(id, row.url.toString())
            Track(id, row.title, card.title, row.durationMs, card.artwork, SOURCE_SPOKEN_AUDIO, card.title)
        }.distinctBy { it.uid }
        editor.apply()
        tracks
    }

    fun uri(id: String): Uri? {
        val url = links.getString(id, null)?.let(::https) ?: return null
        publicAddresses(url.host)
        return Uri.parse(url.toString())
    }

    private fun books(url: HttpUrl): List<JSONObject> =
        objects(JSONObject(read(url).toString(Charsets.UTF_8)).optJSONArray("books"))

    private fun read(url: HttpUrl): ByteArray = client.newCall(Request.Builder().url(url)
        .header("User-Agent", "Spokify audio player").build()).execute().use { response ->
        if (!response.isSuccessful) throw IOException("Request failed (" + response.code + ")")
        val source = response.body.source()
        if (source.request(4 * 1024 * 1024 + 1L)) throw IOException("Audio feed is too large")
        source.readByteArray()
    }

    private data class SpokenTrack(val title: String, val url: HttpUrl, val durationMs: Long = 0L)

    private fun episodes(xml: ByteArray, enclosureUrl: (String) -> HttpUrl? = ::https): List<SpokenTrack> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        parser.setInput(ByteArrayInputStream(xml), null)
        val results = mutableListOf<SpokenTrack>()
        var depth = -1
        var title = ""
        var url: HttpUrl? = null
        var duration = 0L
        while (parser.next() != XmlPullParser.END_DOCUMENT && results.size < 120) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when {
                    parser.name == "item" && depth == -1 -> {
                        depth = parser.depth; title = ""; url = null; duration = 0L
                    }
                    parser.depth == depth + 1 && depth > 0 -> when (parser.name.substringAfter(':')) {
                        "title" -> title = parser.nextText().trim().take(300)
                        "duration" -> duration = parser.nextText().split(':').takeIf { it.size <= 3 }
                            ?.fold(0L) { count, part -> (count * 60 + (part.toLongOrNull() ?: 0)).coerceIn(0, 604800) }
                            ?.times(1_000L) ?: 0L
                        "enclosure" -> {
                            val mime = parser.getAttributeValue(null, "type").orEmpty()
                            if (mime.startsWith("audio/")) url = enclosureUrl(parser.getAttributeValue(null, "url").orEmpty())
                        }
                    }
                }
                XmlPullParser.END_TAG -> if (parser.depth == depth && parser.name == "item") {
                    url?.let { results += SpokenTrack(title, it, duration) }
                    depth = -1
                }
            }
        }
        return results
    }

    private fun objects(array: JSONArray?): List<JSONObject> = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }

    companion object {
        private val BOOKS = "https://librivox.org/api/feed/audiobooks".toHttpUrl()
        private fun https(value: String) = value.toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.port == 443 && '.' in it.host
        }

        private fun bookAudioUrl(value: String): HttpUrl? {
            val raw = value.toHttpUrlOrNull() ?: return null
            if (raw.host != "archive.org" && !raw.host.endsWith(".archive.org") &&
                raw.host != "librivox.org" && !raw.host.endsWith(".librivox.org")) return null
            val secure = if (raw.scheme == "http" && raw.port == 80) raw.newBuilder().scheme("https").port(443).build()
                else raw
            return https(secure.toString())
        }

        private fun publicAddresses(host: String): List<InetAddress> = Dns.SYSTEM.lookup(host).also { addresses ->
            if (addresses.any { it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress ||
                    it.isSiteLocalAddress || it.isMulticastAddress || it.address.size == 16 && it.address[0].toInt() and 0xfe == 0xfc })
                throw UnknownHostException("Non-public audio host")
        }
    }
}
