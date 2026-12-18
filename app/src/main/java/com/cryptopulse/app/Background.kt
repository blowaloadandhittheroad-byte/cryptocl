package com.cryptopulse.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

// ---------------- Storage ----------------

class Store(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("cryptopulse", Context.MODE_PRIVATE)

    var threshold: Int
        get() = p.getInt("threshold", 70)
        set(v) = p.edit().putInt("threshold", v).apply()
    var scanHour: Int
        get() = p.getInt("scanHour", 9)
        set(v) = p.edit().putInt("scanHour", v).apply()
    var newsAlerts: Boolean
        get() = p.getBoolean("newsAlerts", true)
        set(v) = p.edit().putBoolean("newsAlerts", v).apply()
    var dailySummary: Boolean
        get() = p.getBoolean("dailySummary", true)
        set(v) = p.edit().putBoolean("dailySummary", v).apply()

    var lastMoverScan: Long
        get() = p.getLong("lastMoverScan", 0)
        set(v) = p.edit().putLong("lastMoverScan", v).apply()
    var lastNewsScan: Long
        get() = p.getLong("lastNewsScan", 0)
        set(v) = p.edit().putLong("lastNewsScan", v).apply()

    var signals: List<MoverSignal>
        get() = readList("signals") { MoverSignal.from(it) }
        set(v) = p.edit().putString("signals", JSONArray().apply { v.forEach { put(it.toJson()) } }.toString()).apply()
    var news: List<NewsItem>
        get() = readList("news") { NewsItem.from(it) }
        set(v) = p.edit().putString("news", JSONArray().apply { v.forEach { put(it.toJson()) } }.toString()).apply()

    var notifiedMovers: Set<String>
        get() = p.getStringSet("notifiedMovers", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("notifiedMovers", v).apply()
    var notifiedNews: Set<String>
        get() = p.getStringSet("notifiedNews", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("notifiedNews", v).apply()

    private fun <T> readList(key: String, parse: (org.json.JSONObject) -> T): List<T> = try {
        val a = JSONArray(p.getString(key, "[]"))
        (0 until a.length()).map { parse(a.getJSONObject(it)) }
    } catch (e: Exception) {
        emptyList()
    }
}

// ---------------- Scans + alerts ----------------

object Repo {

    fun runMoverScan(ctx: Context, notify: Boolean) {
        val store = Store(ctx)
        val sigs = MoverScanner.scan()
        store.signals = sigs
        store.lastMoverScan = System.currentTimeMillis()
        if (notify) notifyMovers(ctx, store, sigs)
    }

    fun runNewsScan(ctx: Context, notify: Boolean) {
        val store = Store(ctx)
        val items = NewsScanner.scan()
        store.news = items
        store.lastNewsScan = System.currentTimeMillis()
        if (notify && store.newsAlerts) notifyNews(ctx, store, items)
    }

    private fun notifyMovers(ctx: Context, store: Store, sigs: List<MoverSignal>) {
        val today = LocalDate.now().toString()
        val yesterday = LocalDate.now().minusDays(1).toString()
        val sent = store.notifiedMovers.filter { it.startsWith(today) || it.startsWith(yesterday) }.toMutableSet()

        val strong = sigs.filter { it.score >= store.threshold }.take(5)
        for (s in strong) {
            val key = "$today:${s.symbol}"
            if (key in sent) continue
            val why = s.factors.filter { it.points > 0 }.take(2).joinToString(" + ") { it.label.lowercase() }
            Notifier.show(
                ctx, s.symbol.hashCode(), Notifier.CH_MOVERS,
                "⚡ ${s.base}: unusual momentum (${s.score}/100)",
                "${signed(s.change24h)}% in 24h — $why. Tap to see the full reasoning and the liquidation risk before any leveraged trade.",
                tab = "movers", symbol = s.symbol,
            )
            sent += key
        }
        if (strong.isEmpty() && store.dailySummary) {
            val top = sigs.firstOrNull()
            Notifier.show(
                ctx, 1, Notifier.CH_MOVERS, "Daily scan done: no strong setups",
                if (top != null) "Highest score today: ${top.base} at ${top.score}/100 (alert level is ${store.threshold})." else "No data today.",
                tab = "movers", symbol = null,
            )
        }
        store.notifiedMovers = sent
    }

    private fun notifyNews(ctx: Context, store: Store, items: List<NewsItem>) {
        val sent = store.notifiedNews.toMutableList()
        val fresh = items.filter {
            it.isMajor && it.link !in sent && it.publishedAt > 0 &&
                System.currentTimeMillis() - it.publishedAt < 6 * 3_600_000L
        }.take(3)
        for (n in fresh) {
            Notifier.show(ctx, n.link.hashCode(), Notifier.CH_NEWS, "🔥 ${n.source}", n.title, tab = "news", symbol = null)
            sent += n.link
        }
        store.notifiedNews = sent.takeLast(400).toSet()
    }
}

// ---------------- Notifications ----------------

object Notifier {
    const val CH_MOVERS = "movers"
    const val CH_NEWS = "news"

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_MOVERS, "Daily mover alerts", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_NEWS, "Breaking crypto news", NotificationManager.IMPORTANCE_HIGH))
    }

    @SuppressLint("MissingPermission")
    fun show(ctx: Context, id: Int, channel: String, title: String, text: String, tab: String, symbol: String?) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannels(ctx)
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("tab", tab)
            putExtra("symbol", symbol)
        }
        val pi = PendingIntent.getActivity(ctx, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_bolt)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}

// ---------------- Background workers ----------------

class MoversWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            Repo.runMoverScan(applicationContext, notify = true); Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

class NewsWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            Repo.runNewsScan(applicationContext, notify = true); Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }
}

object Scheduler {
    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Movers: once a day at the chosen hour. News: every 3 hours, so breaking stories arrive quickly. */
    fun schedule(ctx: Context, reschedule: Boolean = false) {
        val wm = WorkManager.getInstance(ctx)
        val hour = Store(ctx).scanHour
        val now = ZonedDateTime.now()
        var next = now.withHour(hour).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delay = Duration.between(now, next).toMinutes()

        val movers = PeriodicWorkRequestBuilder<MoversWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delay, TimeUnit.MINUTES).setConstraints(net).build()
        wm.enqueueUniquePeriodicWork(
            "daily-movers",
            if (reschedule) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP,
            movers,
        )

        val news = PeriodicWorkRequestBuilder<NewsWorker>(3, TimeUnit.HOURS).setConstraints(net).build()
        wm.enqueueUniquePeriodicWork("news", ExistingPeriodicWorkPolicy.KEEP, news)
    }
}
