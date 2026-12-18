package com.cryptopulse.app

import android.text.Html
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.StringReader
import java.text.SimpleDateFormat
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pulls headlines from major crypto news RSS feeds and flags "groundbreaking" stories:
 * big-event keywords (hacks, approvals, bans, rate decisions...) plus the same story
 * being covered by several outlets at once.
 */
object NewsScanner {

    private val FEEDS = listOf(
        "CoinDesk" to "https://www.coindesk.com/arc/outboundfeeds/rss/",
        "Cointelegraph" to "https://cointelegraph.com/rss",
        "Decrypt" to "https://decrypt.co/feed",
        "The Block" to "https://www.theblock.co/rss.xml",
        "Bitcoin Magazine" to "https://bitcoinmagazine.com/.rss/full/",
    )

    private val BIG_EVENT = Regex(
        "\\b(approv\\w*|hack(ed|s|er|ers)?|exploit\\w*|bankrupt\\w*|insolven\\w*|collaps\\w*|ban(s|ned)?|" +
            "strategic (bitcoin |crypto )?reserve|rate (cut|hike)s?|halt\\w*|delist\\w*|all-time high|record high|" +
            "crash\\w*|plung\\w*|soar\\w*|liquidat\\w*|emergency|seiz\\w*|arrest\\w*|indict\\w*)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val HEAVY_PLAYERS = Regex(
        "\\b(sec|etfs?|blackrock|fidelity|fed|federal reserve|fomc|powell|lawsuit|sues|sued|regulat\\w*|" +
            "legislation|senate|congress|white house|trump|treasury|binance|coinbase|tether|stablecoins?|" +
            "listing|acqui\\w*|billion|trillion)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val ACRONYMS = setOf("sec", "etf", "etfs", "fed", "fomc")
    private val MAJORS =Regex("\\b(bitcoin|btc|ethereum|eth|ether|solana|xrp|bnb)\\b", RegexOption.IGNORE_CASE)

    private val STOP = setOf(
        "the", "and", "for", "with", "from", "that", "this", "into", "over", "after", "amid", "says", "said",
        "will", "could", "would", "about", "what", "why", "how", "price", "crypto", "market", "markets", "new",
        "its", "his", "her", "are", "was", "has", "have", "than", "more", "week", "today", "analysis",
    )

    private data class Raw(val title: String, val link: String, val source: String, val time: Long)

    fun scan(): List<NewsItem> {
        val raw = mutableListOf<Raw>()
        var ok = 0
        for ((src, url) in FEEDS) {
            try { raw += parse(Net.get(url), src); ok++ } catch (_: Exception) { }
        }
        if (ok == 0) throw IOException("Couldn't reach any news source")

        val cutoff = System.currentTimeMillis() - 48 * 3_600_000L
        val items = raw.filter { it.time == 0L || it.time >= cutoff }.distinctBy { it.link }
        val toks = items.map { tokens(it.title) }

        return items.mapIndexed { i, r ->
            val outlets = items.indices
                .filter { j -> j == i || similar(toks[i], toks[j]) }
                .map { items[it].source }.toSet().size
            score(r, outlets)
        }.sortedWith(compareByDescending<NewsItem> { it.isMajor }.thenByDescending { it.publishedAt }).take(120)
    }

    private fun score(r: Raw, outlets: Int): NewsItem {
        var s = 0
        val reasons = mutableListOf<String>()

        val big = BIG_EVENT.findAll(r.title).map { it.value.lowercase() }.toSet()
        if (big.isNotEmpty()) {
            s += minOf(big.size, 2) * 25
            reasons += "Big-event words: ${big.joinToString()}"
        }
        val heavy = HEAVY_PLAYERS.findAll(r.title).map { val v = it.value.lowercase(); if (v in ACRONYMS) v.uppercase() else v }.toSet()
        if (heavy.isNotEmpty()) {
            s += minOf(heavy.size, 2) * 10
            reasons += "Market-moving players/topics: ${heavy.joinToString()}"
        }
        if (MAJORS.containsMatchIn(r.title)) s += 5

        when {
            outlets >= 3 -> { s += 30; reasons += "Covered by $outlets outlets at once" }
            outlets == 2 -> { s += 15; reasons += "Covered by 2 outlets" }
        }
        if (r.time > 0 && System.currentTimeMillis() - r.time < 6 * 3_600_000L) s += 10

        return NewsItem(r.title, r.link, r.source, r.time, s.coerceAtMost(100), reasons, outlets)
    }

    private fun tokens(t: String): Set<String> =
        t.lowercase().split(Regex("[^a-z0-9$]+")).filter { it.length >= 3 && it !in STOP }.toSet()

    private fun similar(a: Set<String>, b: Set<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val inter = a.intersect(b).size
        return inter >= 2 && inter.toDouble() / a.union(b).size >= 0.3
    }

    // ---------- RSS / Atom parsing ----------

    private fun parse(xmlIn: String, source: String): List<Raw> {
        val xml = xmlIn.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        try { p.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) } catch (_: Exception) { }
        p.setInput(StringReader(xml))

        val out = mutableListOf<Raw>()
        var inItem = false
        var title = ""; var link = ""; var date = ""
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                val n = p.name.lowercase()
                when {
                    n == "item" || n == "entry" -> { inItem = true; title = ""; link = ""; date = "" }
                    inItem && n == "title" -> title = readText(p)
                    inItem && n == "link" -> {
                        val href = p.getAttributeValue(null, "href")
                        if (href != null) { if (link.isEmpty()) link = href } else link = readText(p)
                    }
                    inItem && (n == "pubdate" || n == "published" || n == "updated" || n == "dc:date") ->
                        if (date.isEmpty()) date = readText(p)
                }
            } else if (ev == XmlPullParser.END_TAG) {
                val n = p.name.lowercase()
                if ((n == "item" || n == "entry") && inItem) {
                    inItem = false
                    if (title.isNotBlank() && link.isNotBlank()) out += Raw(clean(title), link.trim(), source, parseDate(date))
                }
            }
            ev = p.next()
        }
        return out
    }

    private fun readText(p: XmlPullParser): String {
        val sb = StringBuilder()
        val depth = p.depth
        var ev = p.next()
        while (!(ev == XmlPullParser.END_TAG && p.depth == depth) && ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.TEXT || ev == XmlPullParser.CDSECT) sb.append(p.text)
            ev = p.next()
        }
        return sb.toString()
    }

    private fun clean(s: String): String =
        Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()

    private val RFC = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEE, d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss zzz",
    )

    private fun parseDate(s: String): Long {
        val t = s.trim()
        if (t.isEmpty()) return 0L
        try { return OffsetDateTime.parse(t).toInstant().toEpochMilli() } catch (_: Exception) { }
        try { return ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() } catch (_: Exception) { }
        for (pat in RFC) {
            try { return SimpleDateFormat(pat, Locale.US).parse(t)!!.time } catch (_: Exception) { }
        }
        return 0L
    }
}
