@file:OptIn(ExperimentalMaterial3Api::class)

package com.cryptopulse.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Gold = Color(0xFFF0B90B)
private val Green = Color(0xFF2EBD85)
private val Red = Color(0xFFF6465D)
private val Bg = Color(0xFF0E1116)
private val CardBg = Color(0xFF181C24)
private val Muted = Color(0xFF8B93A1)

class MainActivity : ComponentActivity() {
    private val tab = mutableIntStateOf(0)
    private val focusSymbol = mutableStateOf<String?>(null)
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notifier.ensureChannels(this)
        Scheduler.schedule(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        handle(intent)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Gold, onPrimary = Color.Black, background = Bg, surface = CardBg,
                    onBackground = Color.White, onSurface = Color.White, secondaryContainer = Color(0xFF2A2F3A),
                ),
            ) { App(tab, focusSymbol) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        when (i?.getStringExtra("tab")) {
            "movers" -> { tab.intValue = 0; focusSymbol.value = i.getStringExtra("symbol") }
            "news" -> tab.intValue = 1
        }
    }
}

@Composable
private fun App(tab: MutableIntState, focus: MutableState<String?>) {
    val tabs = listOf("📈" to "Movers", "📰" to "News", "💬" to "Quotes", "⚙️" to "Settings")
    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = CardBg) {
                tabs.forEachIndexed { i, (icon, label) ->
                    NavigationBarItem(
                        selected = tab.intValue == i,
                        onClick = { tab.intValue = i },
                        icon = { Text(icon, fontSize = 20.sp) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(Bg)) {
            when (tab.intValue) {
                0 -> MoversScreen(focus)
                1 -> NewsScreen()
                2 -> QuotesScreen()
                else -> SettingsScreen()
            }
        }
    }
}

// ---------------- Movers ----------------

@Composable
private fun MoversScreen(focus: MutableState<String?>) {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    val scope = rememberCoroutineScope()
    var signals by remember { mutableStateOf(store.signals) }
    var last by remember { mutableLongStateOf(store.lastMoverScan) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    fun refresh() {
        scope.launch {
            loading = true; error = null
            try {
                withContext(Dispatchers.IO) { Repo.runMoverScan(ctx, notify = false) }
                signals = store.signals; last = store.lastMoverScan
            } catch (e: Exception) {
                error = "Scan failed: ${e.message ?: "network error"}"
            }
            loading = false
        }
    }

    LaunchedEffect(focus.value) {
        val sym = focus.value ?: return@LaunchedEffect
        signals = store.signals
        expanded = sym
        val idx = signals.indexOfFirst { it.symbol == sym }
        if (idx >= 0) listState.animateScrollToItem(idx + 2)
        focus.value = null
    }
    LaunchedEffect(Unit) { if (signals.isEmpty()) refresh() }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Header(
                "Today's top 30 movers",
                if (last > 0) "Biggest Binance coins · scanned ${timeAgo(last)}" else "Biggest Binance coins",
                loading,
            ) { refresh() }
        }
        item {
            Text(
                "Score = how much a coin looks like the start of an outsized run (volume, breakout, momentum, futures crowding). " +
                    "Tap any coin for the reasoning. High scores are not predictions — most don't double.",
                color = Muted, fontSize = 12.sp,
            )
        }
        error?.let { item { ErrorBox(it) } }
        items(signals, key = { it.symbol }) { s ->
            MoverCard(s, expanded == s.symbol, store.threshold) {
                expanded = if (expanded == s.symbol) null else s.symbol
            }
        }
    }
}

@Composable
private fun MoverCard(s: MoverSignal, open: Boolean, threshold: Int, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val scoreColor = when {
        s.score >= threshold -> Gold
        s.score >= 45 -> Color(0xFFB0B8C4)
        else -> Color(0xFF59606C)
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardBg).clickable(onClick = onClick).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.base, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("${fmtPrice(s.price)} USDT · vol ${fmtVolume(s.quoteVolume)}", color = Muted, fontSize = 12.sp)
            }
            Text(
                "${signed(s.change24h)}%",
                color = if (s.change24h >= 0) Green else Red, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
            )
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(scoreColor.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) { Text("${s.score}", color = scoreColor, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        }

        if (open) {
            Spacer(Modifier.height(12.dp))
            Text("Why this score", fontWeight = FontWeight.SemiBold, color = Gold)
            Spacer(Modifier.height(6.dp))
            s.factors.forEach { fct ->
                Row(Modifier.padding(vertical = 4.dp)) {
                    val pc = when { fct.points > 0 -> Green; fct.points < 0 -> Red; else -> Muted }
                    Text(
                        if (fct.points == 0) "  0" else (if (fct.points > 0) "+${fct.points}" else "${fct.points}"),
                        color = pc, fontWeight = FontWeight.Bold, modifier = Modifier.width(40.dp),
                    )
                    Column {
                        Text(fct.label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(fct.detail, color = Color(0xFFC9CED6), fontSize = 13.sp)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Red.copy(alpha = 0.10f)).padding(12.dp)) {
                Text("Leverage reality check", fontWeight = FontWeight.SemiBold, color = Red)
                Spacer(Modifier.height(4.dp))
                val lines = mutableListOf<String>()
                if (s.atrPct > 0) {
                    val liq = (100 / s.atrPct).toInt().coerceAtLeast(1)
                    lines += "A normal day for ${s.base} swings about ${s.atrPct.f()}%."
                    lines += "At 10x you're liquidated by roughly a 10% move against you (less after fees). At about ${liq}x or more, one ordinary day's swing could wipe the position."
                }
                lines += when (s.hasFutures) {
                    true -> "Binance perpetual futures available" + (s.fundingPct?.let { " · funding ${it.f(3)}%" } ?: "") + "."
                    false -> "No Binance perpetual found for this coin."
                    null -> "Couldn't check futures (API unreachable from your network)."
                }
                lines += "Coins rarely double in a day, and most high-score setups don't. Size so a wipe-out wouldn't hurt."
                lines.forEach { Text("• $it", fontSize = 13.sp, color = Color(0xFFE6C9CD)) }
            }

            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.binance.com/en/trade/${s.base}_USDT")))
            }) { Text("Open chart on Binance") }
        }
    }
}

// ---------------- News ----------------

@Composable
private fun NewsScreen() {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf(store.news) }
    var last by remember { mutableLongStateOf(store.lastNewsScan) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var majorOnly by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            loading = true; error = null
            try {
                withContext(Dispatchers.IO) { Repo.runNewsScan(ctx, notify = false) }
                items = store.news; last = store.lastNewsScan
            } catch (e: Exception) {
                error = "Couldn't load news: ${e.message ?: "network error"}"
            }
            loading = false
        }
    }
    LaunchedEffect(Unit) { if (items.isEmpty() || System.currentTimeMillis() - last > 30 * 60_000) refresh() }

    val shown = if (majorOnly) items.filter { it.isMajor } else items
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Header("Crypto news", if (last > 0) "5 outlets · updated ${timeAgo(last)}" else "5 outlets", loading) { refresh() }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = majorOnly, onCheckedChange = { majorOnly = it })
                Spacer(Modifier.width(10.dp))
                Text("🔥 Groundbreaking only (${items.count { it.isMajor }})")
            }
        }
        error?.let { item { ErrorBox(it) } }
        if (shown.isEmpty() && !loading) item { Text("Nothing here yet.", color = Muted) }
        items(shown, key = { it.link }) { n ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardBg)
                    .clickable { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(n.link))) }.padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (n.isMajor) {
                        Text(
                            "🔥 MAJOR", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Gold).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("${n.source} · ${timeAgo(n.publishedAt)}", color = Muted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text(n.title, fontSize = 15.sp, fontWeight = if (n.isMajor) FontWeight.SemiBold else FontWeight.Normal)
                if (n.isMajor && n.reasons.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(n.reasons.joinToString(" · "), color = Gold.copy(alpha = 0.85f), fontSize = 12.sp)
                }
            }
        }
    }
}

// ---------------- Quotes ----------------

@Composable
private fun QuotesScreen() {
    var q by remember { mutableStateOf(Quotes.ofTheDay()) }
    var isDaily by remember { mutableStateOf(true) }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (isDaily) "QUOTE OF THE DAY" else q.kind.uppercase(), color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(20.dp))
        Text("“${q.text}”", fontSize = 24.sp, lineHeight = 32.sp, fontStyle = FontStyle.Italic)
        Spacer(Modifier.height(16.dp))
        Text("— ${q.author}", color = Muted, fontSize = 15.sp, modifier = Modifier.align(Alignment.End))
        Spacer(Modifier.height(40.dp))
        Button(onClick = { q = Quotes.random(q); isDaily = false }) { Text("Another one") }
    }
}

// ---------------- Settings ----------------

@Composable
private fun SettingsScreen() {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    val scope = rememberCoroutineScope()
    var threshold by remember { mutableFloatStateOf(store.threshold.toFloat()) }
    var hour by remember { mutableFloatStateOf(store.scanHour.toFloat()) }
    var news by remember { mutableStateOf(store.newsAlerts) }
    var summary by remember { mutableStateOf(store.dailySummary) }
    var status by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings", fontSize = 24.sp, fontWeight = FontWeight.Bold)

        Text("Alert me when a coin scores ${threshold.toInt()} or more", fontWeight = FontWeight.SemiBold)
        Slider(
            value = threshold, onValueChange = { threshold = it }, valueRange = 40f..95f, steps = 10,
            onValueChangeFinished = { store.threshold = threshold.toInt() },
        )
        Text("Lower = more alerts, more noise. 70 is a good start.", color = Muted, fontSize = 12.sp)

        Text("Daily scan time: ${"%02d".format(hour.toInt())}:00", fontWeight = FontWeight.SemiBold)
        Slider(
            value = hour, onValueChange = { hour = it }, valueRange = 0f..23f, steps = 22,
            onValueChangeFinished = { store.scanHour = hour.toInt(); Scheduler.schedule(ctx, reschedule = true) },
        )
        Text("Binance's daily candle closes at 02:00 Israel time, so any time after that sees a fresh day. Android may delay the scan a bit to save battery.", color = Muted, fontSize = 12.sp)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Breaking-news alerts", Modifier.weight(1f))
            Switch(checked = news, onCheckedChange = { news = it; store.newsAlerts = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Daily summary even when nothing scores high", Modifier.weight(1f))
            Switch(checked = summary, onCheckedChange = { summary = it; store.dailySummary = it })
        }

        Button(onClick = {
            scope.launch {
                status = "Running both scans…"
                status = try {
                    withContext(Dispatchers.IO) {
                        Repo.runMoverScan(ctx, notify = true)
                        Repo.runNewsScan(ctx, notify = true)
                    }
                    "Done. Alerts (if any) were sent at ${SimpleDateFormat("HH:mm", Locale.US).format(Date())}."
                } catch (e: Exception) {
                    "Failed: ${e.message}"
                }
            }
        }) { Text("Run scan + alerts now (test)") }
        status?.let { Text(it, color = Muted, fontSize = 13.sp) }

        Spacer(Modifier.weight(1f))
        Text(
            "Data: Binance public API, CoinDesk, Cointelegraph, Decrypt, The Block, Bitcoin Magazine. " +
                "This app spots unusual activity; it is not financial advice.",
            color = Muted, fontSize = 11.sp,
        )
    }
}

// ---------------- Shared bits ----------------

@Composable
private fun Header(title: String, subtitle: String, loading: Boolean, onRefresh: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 12.sp)
        }
        if (loading) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
        else TextButton(onClick = onRefresh) { Text("Refresh") }
    }
}

@Composable
private fun ErrorBox(msg: String) {
    Text(
        msg, color = Red, fontSize = 13.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Red.copy(alpha = 0.1f)).padding(12.dp),
    )
}
