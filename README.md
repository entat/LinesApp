# Lines

A personal station board for Israeli public transport. Add a "sign" with one
or more line numbers (comma-separated) and a stop number or stop name (the public stop code printed on the stop
sign), and the app shows the next departures for that line at that stop —
styled like a station sign, with three themes (Default / Orange / LCD).

- Tap a sign to refresh it now; signs also refresh automatically every
  30 seconds while the screen is open.
- Long-press a sign to remove it.
- If a line serves the stop in more than one direction, the app asks
  once which direction to show (per line on multi-line signs) and
  remembers the answer; single-direction lines never prompt.
  Long-press offers changing the choice when directions exist.
- The last known departures are cached, so signs show times immediately
  on launch while fresh data loads.

## Data sources

The UI depends only on the `ArrivalsProvider` interface. The default
`CompositeArrivalsProvider` chains two free, key-less sources:

1. **[curlbus](https://curlbus.app)** — real-time arrivals by stop code
   (`GET https://curlbus.app/<stop_code>` with `Accept: application/json`).
   curlbus is a third-party service run by a single developer that
   republishes the Ministry of Transport SIRI feed. It has **no SLA and
   no official terms of use**, so it is suitable for a personal/course
   project, not a commercial product.
2. **[Open Bus Stride API](https://open-bus-stride-api.hasadna.org.il/docs)**
   (Public Knowledge Workshop / Hasadna) — planned GTFS timetable arrivals,
   used as a fallback when live data is unavailable or empty. These times
   are always labelled **"According to timetable"** in the UI and are never
   presented as real-time.

Adding a sign validates that the stop exists and that the line actually
stops there (checked against the timetable over the coming week, so it
works at night and on Shabbat too). A stop can also be found by typing
its name in Hebrew and picking from the suggestions: the Stride API has
no search-by-name filter, so the full stop list is downloaded once
(paged), cached on disk for a week, and searched locally.

No API keys are used or stored anywhere in the app.

## Architecture

```
MainActivity ── ArrivalsProvider ── CompositeArrivalsProvider
                                        ├─ CurlbusProvider   (live)
                                        └─ OpenBusProvider   (planned fallback)
SignData: line + stopCode + cached List<Arrival> + last-updated time
SignAdapter: renders loading / error (tap to retry) / empty / ready states
```

Signs saved by older versions (line + station + hard-coded rows) are
migrated automatically on first launch; existing signs are kept.

## Future: official SIRI

Official Ministry of Transport SIRI-SM access requires registration and a
static IP allow-list, so it cannot be called directly from the app. The
intended upgrade path is a small proxy server that holds the RequestorRef,
queries SIRI-SM, caches per stop for 15–30 seconds, and serves simple JSON.
That becomes one more `ArrivalsProvider` implementation at the front of the
composite chain — no UI changes. A RequestorRef must never ship inside the
APK, where anyone could extract it.

## Updates

The app quietly checks the latest GitHub release of this repository
(at most once a day, no API key) and offers a download when the
release tag is a higher version than the installed app. To publish
an update:

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Build the APK, signed with the same key as the installed app
   (otherwise Android refuses to install it over the old one).
3. Create a GitHub release tagged with the new version, e.g.
   `v1.2`, and attach the APK file to the release.

Plain commits or pull requests do not trigger the update prompt;
only a published release does. A failed check (offline, GitHub
unreachable) is retried on the next launch instead of counting
as an up-to-date answer, and each version is offered once.
Installation itself always goes through Android's normal
installer confirmation.

## Easter egg

Ten taps on the app name in the header and the duck shows up,
sombrero over its glowing sock, dancing and singing. Only the X
button on the opposite side of the screen dismisses it; tapping
the duck or the app name again just makes it hop.

The music is an original mariachi-flavoured riff generated in
code, with the shout landing on the beat. No recording ships
with the app.

## Building

Android Studio, or:

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Unit tests cover parsing of saved real curlbus / Open Bus responses
(`app/src/test/resources/`).

## Credits

Hebrew text on the sign uses a display font matching the theme, embedded
Base64-encoded in `assets/` (subset to Latin + Hebrew) and decoded on
first use:

- Default theme: **Karantina Bold** by Rony Koch, from
  [Google Fonts](https://fonts.google.com/specimen/Karantina).
- Orange dot-matrix theme: **DotMatrix Sans Bold** by Stefan Schmidt,
  from [github.com/Gissio/font_DotMatrix](https://github.com/Gissio/font_DotMatrix).
- LCD theme: **Handjet Black**, from
  [Google Fonts](https://fonts.google.com/specimen/Handjet).

All three are under the SIL Open Font License 1.1.
