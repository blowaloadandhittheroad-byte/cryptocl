# CryptoPulse (Android)

Four tabs:

- **Movers**: every day at your chosen hour, takes the 100 biggest Binance USDT coins by volume, picks the 30 with the largest 24h moves, and scores each 0–100. If a coin passes your alert level, you get a phone notification. Tap a coin to see why it scored that way, plus a leverage risk check.
- **News**: checks CoinDesk, Cointelegraph, Decrypt, The Block and Bitcoin Magazine every 3 hours. It flags 🔥 groundbreaking stories (hacks, approvals, bans, rate decisions, or the same story covered by several outlets) and notifies you.
- **Quotes**: a quote of the day plus random money and mindset quotes.
- **Settings**: alert level, scan time, news alerts on or off, and a "run now" test button.

## How the score works

| Signal | Points |
|---|---|
| 24h volume vs 20-day average (≥3× / ≥2× / ≥1.5× / weak) | +25 / +15 / +8 / −10 |
| 24h move (+10–25% / +5–10% / >25% already extended / falling) | +15 / +8 / +5 / −15 |
| Price above its 20-day high (breakout) / within 3% of it | +20 / +10 |
| RSI 55–75 healthy / 75–85 hot / >85 overheated / <45 weak | +10 / +3 / −10 / −5 |
| Daily ranges expanding (5-day vs 20-day ≥1.5×) | +10 |
| 7-day uptrend / 7-day downtrend worse than −15% | +5 / −5 |
| Futures funding: negative while price rises (squeeze) / very high (crowded) | +15 / −10 |

You can change these rules in `MoverScanner.kt` → `Scoring`.

## Build it

**Option A, no coding tools (GitHub builds it for you)**
1. Create a free GitHub account and a new repository, then upload this whole folder.
2. Open the **Actions** tab. The "Build APK" job runs automatically and takes about 5 minutes.
3. Open the finished run and download **CryptoPulse-apk** under Artifacts. Unzip it and send `app-debug.apk` to your phone.
4. On the phone, open the APK and allow "install unknown apps" when asked.

**Option B, Android Studio**
Open the folder in Android Studio, let it sync, plug in your phone (with USB debugging on) and press ▶ Run.

## Notes
- After installing, allow notifications. To make sure the daily scan isn't killed, go to Settings → Apps → CryptoPulse → Battery and choose **Unrestricted**.
- If `api.binance.com` is blocked on your network, the app automatically switches to Binance's public data mirror.
- This app spots unusual market activity. It does not predict prices and it is not financial advice.
