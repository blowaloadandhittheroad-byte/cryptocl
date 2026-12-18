package com.cryptopulse.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.abs

/** One reason that pushed a coin's score up or down. */
data class Factor(val label: String, val points: Int, val detail: String) {
    fun toJson(): JSONObject = JSONObject().put("l", label).put("p", points).put("d", detail)

    companion object {
        fun from(o: JSONObject) = Factor(o.getString("l"), o.getInt("p"), o.getString("d"))
    }
}

data class MoverSignal(
    val symbol: String,
    val price: Double,
    val change24h: Double,
    val quoteVolume: Double,
    val score: Int,
    val factors: List<Factor>,
    val atrPct: Double,          // average daily range, % of price
    val hasFutures: Boolean?,    // null = unknown (futures API unreachable)
    val fundingPct: Double?,
) {
    val base: String get() = symbol.removeSuffix("USDT")

    fun toJson(): JSONObject = JSONObject()
        .put("s", symbol).put("pr", price).put("c", change24h).put("qv", quoteVolume)
        .put("sc", score).put("atr", atrPct)
        .put("hf", when (hasFutures) { true -> 1; false -> 0; null -> -1 })
        .put("fr", fundingPct ?: JSONObject.NULL)
        .put("f", JSONArray().apply { factors.forEach { put(it.toJson()) } })

    companion object {
        fun from(o: JSONObject): MoverSignal {
            val fa = o.getJSONArray("f")
            return MoverSignal(
                symbol = o.getString("s"),
                price = o.getDouble("pr"),
                change24h = o.getDouble("c"),
                quoteVolume = o.getDouble("qv"),
                score = o.getInt("sc"),
                factors = (0 until fa.length()).map { Factor.from(fa.getJSONObject(it)) },
                atrPct = o.getDouble("atr"),
                hasFutures = when (o.getInt("hf")) { 1 -> true; 0 -> false; else -> null },
                fundingPct = if (o.isNull("fr")) null else o.getDouble("fr"),
            )
        }
    }
}

data class NewsItem(
    val title: String,
    val link: String,
    val source: String,
    val publishedAt: Long,
    val score: Int,
    val reasons: List<String>,
    val outlets: Int,
) {
    val isMajor: Boolean get() = score >= MAJOR_NEWS_SCORE

    fun toJson(): JSONObject = JSONObject()
        .put("t", title).put("l", link).put("s", source).put("p", publishedAt)
        .put("sc", score).put("o", outlets)
        .put("r", JSONArray().apply { reasons.forEach { put(it) } })

    companion object {
        const val MAJOR_NEWS_SCORE = 50
        fun from(o: JSONObject): NewsItem {
            val r = o.getJSONArray("r")
            return NewsItem(
                o.getString("t"), o.getString("l"), o.getString("s"), o.getLong("p"),
                o.getInt("sc"), (0 until r.length()).map { r.getString(it) }, o.getInt("o"),
            )
        }
    }
}

object Net {
    fun get(url: String, timeoutMs: Int = 15_000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) CryptoPulse/1.0")
        c.setRequestProperty("Accept", "*/*")
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP $code from ${URL(url).host}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

fun Double.f(decimals: Int = 1): String = String.format(Locale.US, "%.${decimals}f", this)

fun fmtPrice(p: Double): String = when {
    p >= 1000 -> String.format(Locale.US, "%,.0f", p)
    p >= 1 -> String.format(Locale.US, "%.3f", p)
    p >= 0.01 -> String.format(Locale.US, "%.5f", p)
    else -> String.format(Locale.US, "%.8f", p)
}

fun fmtVolume(v: Double): String = when {
    v >= 1e9 -> "$${(v / 1e9).f(2)}B"
    v >= 1e6 -> "$${(v / 1e6).f(1)}M"
    else -> "$${(v / 1e3).f(0)}K"
}

fun signed(v: Double, d: Int = 1): String = (if (v >= 0) "+" else "−") + abs(v).f(d)

fun timeAgo(ms: Long): String {
    if (ms <= 0) return ""
    val m = (System.currentTimeMillis() - ms) / 60_000
    return when {
        m < 1 -> "just now"
        m < 60 -> "${m}m ago"
        m < 48 * 60 -> "${m / 60}h ago"
        else -> "${m / 1440}d ago"
    }
}
