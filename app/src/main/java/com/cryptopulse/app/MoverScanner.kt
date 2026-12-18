package com.cryptopulse.app

import org.json.JSONArray
import java.io.IOException
import kotlin.math.abs
import kotlin.math.max

/**
 * Scans Binance:
 *  1. Takes the biggest USDT pairs by 24h trading volume (the "big" coins).
 *  2. From those, picks the 30 with the largest 24h % moves (the "movers").
 *  3. Scores each mover 0–100 on how much it looks like the start of an outsized run.
 */
object MoverScanner {

    // data-api.binance.vision is Binance's public market-data mirror, used if the main host is blocked.
    private val SPOT_HOSTS = listOf("https://api.binance.com", "https://data-api.binance.vision")

    private val STABLES = setOf(
        "USDC", "FDUSD", "TUSD", "DAI", "USDP", "BUSD", "EUR", "USDE", "PYUSD", "AEUR",
        "XUSD", "USD1", "EURI", "BFUSD", "RLUSD", "USDS", "GBP", "TRY", "BRL", "PAXG",
    )

    data class Tick(val symbol: String, val price: Double, val chg: Double, val qv: Double)
    data class Candle(val high: Double, val low: Double, val close: Double, val qv: Double)

    private fun spotGet(path: String): String {
        var last: Exception? = null
        for (h in SPOT_HOSTS) {
            try { return Net.get(h + path) } catch (e: Exception) { last = e }
        }
        throw last ?: IOException("Binance unreachable")
    }

    fun scan(universeSize: Int = 100, moversCount: Int = 30): List<MoverSignal> {
        val arr = JSONArray(spotGet("/api/v3/ticker/24hr"))
        val all = ArrayList<Tick>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val s = o.getString("symbol")
            if (!s.endsWith("USDT")) continue
            val base = s.removeSuffix("USDT")
            if (base.isEmpty() || base in STABLES) continue
            val price = o.optString("lastPrice").toDoubleOrNull() ?: continue
            val chg = o.optString("priceChangePercent").toDoubleOrNull() ?: continue
            val qv = o.optString("quoteVolume").toDoubleOrNull() ?: continue
            if (price <= 0 || qv <= 0) continue
            all += Tick(s, price, chg, qv)
        }
        if (all.isEmpty()) throw IOException("Binance returned no data")

        val universe = all.sortedByDescending { it.qv }.take(universeSize)
        val movers = universe.sortedByDescending { abs(it.chg) }.take(moversCount)
        val funding = loadFunding()

        return movers.mapNotNull { t ->
            try { Scoring.score(t, klines(t.symbol), funding) } catch (e: Exception) { null }
        }.sortedByDescending { it.score }
    }

    private fun klines(symbol: String): List<Candle> {
        val a = JSONArray(spotGet("/api/v3/klines?symbol=$symbol&interval=1d&limit=60"))
        return (0 until a.length()).map {
            val r = a.getJSONArray(it)
            Candle(r.getString(2).toDouble(), r.getString(3).toDouble(), r.getString(4).toDouble(), r.getString(7).toDouble())
        }
    }

    /** Perpetual futures funding rates (as %), keyed by symbol. Empty if futures API is unreachable. */
    private fun loadFunding(): Map<String, Double> = try {
        val a = JSONArray(Net.get("https://fapi.binance.com/fapi/v1/premiumIndex"))
        (0 until a.length()).mapNotNull {
            val o = a.getJSONObject(it)
            val r = o.optString("lastFundingRate").toDoubleOrNull() ?: return@mapNotNull null
            o.getString("symbol") to r * 100
        }.toMap()
    } catch (e: Exception) {
        emptyMap()
    }
}

object Scoring {

    fun score(t: MoverScanner.Tick, k: List<MoverScanner.Candle>, funding: Map<String, Double>): MoverSignal {
        val closed = if (k.size > 1) k.dropLast(1) else k   // last candle = today, still open
        val price = t.price
        val chg = t.chg
        val f = mutableListOf<Factor>()

        if (closed.size < 15) {
            f += Factor("New listing", 0, "Only ${closed.size} days of trading history, so these signals are less reliable.")
        }

        // 1. Volume vs normal
        val volWin = closed.takeLast(20)
        if (volWin.isNotEmpty()) {
            val avg = volWin.map { it.qv }.average()
            if (avg > 0) {
                val vr = t.qv / avg
                f += when {
                    vr >= 3 -> Factor("Volume surge", 25, "Last 24h volume is ${vr.f()}× the 20-day average. That much new money usually means something is happening.")
                    vr >= 2 -> Factor("High volume", 15, "Volume is ${vr.f()}× the 20-day average.")
                    vr >= 1.5 -> Factor("Rising volume", 8, "Volume is ${vr.f()}× the 20-day average.")
                    vr < 0.8 -> Factor("Weak volume", -10, "Volume is only ${vr.f()}× normal, so the move has little conviction behind it.")
                    else -> Factor("Normal volume", 0, "Volume is ${vr.f()}× the 20-day average, nothing unusual.")
                }
            }
        }

        // 2. Momentum
        f += when {
            chg >= 25 -> Factor("Already extended", 5, "Up ${chg.f()}% in 24h. Much of the move may already be done, and late entries often buy the top.")
            chg >= 10 -> Factor("Strong momentum", 15, "Up ${chg.f()}% in 24h.")
            chg >= 5 -> Factor("Positive momentum", 8, "Up ${chg.f()}% in 24h.")
            chg <= -5 -> Factor("Falling", -15, "Down ${abs(chg).f()}% in 24h. This is a mover to the downside.")
            else -> Factor("Flat", 0, "${signed(chg)}% in 24h.")
        }

        // 3. Breakout above the 20-day range
        val hWin = closed.takeLast(20)
        if (hWin.size >= 10) {
            val hi = hWin.maxOf { it.high }
            val dist = (price / hi - 1) * 100
            f += when {
                price > hi -> Factor("Breakout", 20, "Price ${fmtPrice(price)} is above the 20-day high of ${fmtPrice(hi)}. Breaks to new highs are where big runs usually start.")
                dist >= -3 -> Factor("Near breakout", 10, "Price is ${abs(dist).f()}% below the 20-day high of ${fmtPrice(hi)}.")
                else -> Factor("Inside range", 0, "Price is ${abs(dist).f()}% under the 20-day high.")
            }
        }

        // 4. RSI(14)
        rsi(closed.map { it.close } + price)?.let { r ->
            f += when {
                r > 85 -> Factor("Overheated", -10, "RSI is ${r.f(0)} (above 85). Very overbought; sharp pullbacks are common from here.")
                r >= 75 -> Factor("Hot", 3, "RSI ${r.f(0)}: strong, but getting stretched.")
                r >= 55 -> Factor("Healthy strength", 10, "RSI ${r.f(0)}: a strong trend without being extreme.")
                r < 45 -> Factor("Weak trend", -5, "RSI ${r.f(0)}: sellers are in control.")
                else -> Factor("Neutral RSI", 0, "RSI ${r.f(0)}.")
            }
        }

        // 5. Volatility expansion
        val trs = trueRanges(closed)
        val atr5 = trs.takeLast(5).avgOrNull()
        val atr14 = trs.takeLast(14).avgOrNull()
        val atr20 = trs.takeLast(20).avgOrNull()
        if (atr5 != null && atr20 != null && atr20 > 0 && trs.size >= 20) {
            val ex = atr5 / atr20
            if (ex >= 1.5) f += Factor("Volatility waking up", 10, "Daily ranges over the last 5 days are ${ex.f()}× wider than the 20-day norm. Big moves tend to come in clusters.")
        }

        // 6. Multi-day trend
        if (closed.size >= 8) {
            val ret7 = (price / closed[closed.size - 7].close - 1) * 100
            if (ret7 > 0 && chg > 0) f += Factor("Multi-day uptrend", 5, "Up ${ret7.f()}% over 7 days, not just today.")
            else if (ret7 < -15) f += Factor("Downtrend", -5, "Down ${abs(ret7).f()}% over 7 days.")
        }

        // 7. Futures funding rate
        val fr = funding[t.symbol] ?: funding["1000${t.symbol}"] ?: funding["1000000${t.symbol}"]
        if (fr != null) {
            f += when {
                fr < -0.01 && chg > 0 -> Factor("Short-squeeze fuel", 15, "Funding is ${fr.f(3)}%: shorts are paying longs while price rises. Forced short covering can push price up fast.")
                fr > 0.05 -> Factor("Crowded longs", -10, "Funding is ${fr.f(3)}%: longs are paying a lot to stay in. Crowded trades often flush out with a sharp drop.")
                else -> Factor("Neutral funding", 0, "Futures funding is ${fr.f(3)}%, no crowding either way.")
            }
        }

        val lastClose = closed.lastOrNull()?.close ?: price
        return MoverSignal(
            symbol = t.symbol,
            price = price,
            change24h = chg,
            quoteVolume = t.qv,
            score = f.sumOf { it.points }.coerceIn(0, 100),
            factors = f.sortedByDescending { abs(it.points) },
            atrPct = if (atr14 != null && lastClose > 0) atr14 / lastClose * 100 else 0.0,
            hasFutures = if (funding.isEmpty()) null else fr != null,
            fundingPct = fr,
        )
    }

    private fun List<Double>.avgOrNull(): Double? = if (isEmpty()) null else average()

    private fun trueRanges(c: List<MoverScanner.Candle>): List<Double> = c.indices.map { i ->
        val k = c[i]
        if (i == 0) k.high - k.low
        else max(k.high - k.low, max(abs(k.high - c[i - 1].close), abs(k.low - c[i - 1].close)))
    }

    private fun rsi(c: List<Double>, n: Int = 14): Double? {
        if (c.size < n + 1) return null
        var g = 0.0
        var l = 0.0
        for (i in 1..n) {
            val d = c[i] - c[i - 1]
            if (d > 0) g += d else l -= d
        }
        g /= n; l /= n
        for (i in n + 1 until c.size) {
            val d = c[i] - c[i - 1]
            g = (g * (n - 1) + max(d, 0.0)) / n
            l = (l * (n - 1) + max(-d, 0.0)) / n
        }
        return if (l == 0.0) 100.0 else 100 - 100 / (1 + g / l)
    }
}
