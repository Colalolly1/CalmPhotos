# CalmPhotos

A calm photos app for the **Bigme HiBreak Pro** e-ink phone.

CalmPhotos is built around one idea: a photo gallery should be quiet. It opens on
every picture on the phone, newest first, grouped by day. Albums and Favourites
are one word away along the bottom. There are no icons, no animation, no
accounts, no cloud, and no network access at all: the app doesn't even hold the
INTERNET permission.

## Features

- **Photos**: one wall of every picture and video, grouped by day under serif
  headings with a count. Show 3, 4 or 5 across (4 by default). Tap to open,
  long-press to start selecting.
- **Months**: a jump list of every month with its count, instead of a fast
  scroller that fights an e-ink refresh. Tap the title to go back to the top.
- **Albums**: the phone's own folders (Camera, Screenshots and so on), two to a
  row with a square cover. Favourites, Videos and Recently deleted appear at the
  top when they have something in them.
- **Viewer**: a photo opens full screen on black with nothing over it. Tap it
  and the words appear over the picture (Favourite, Share, Edit, Delete, Info);
  tap again and they go. Swipe between photos, pinch or double-tap to zoom, pan
  while zoomed. Flick up for Info, flick down to close.
- **Edit**: crop (free, or held to Original, Square, 4:3, 3:4, 16:9, 9:16),
  rotate, flip, brightness and contrast. Save copy writes a new photo beside
  the original, with the original's date so the two sit together. The original
  is never changed. A PNG stays a PNG; everything else is saved as a JPEG, with
  the camera details kept and the location left out.
- **Info**: date and time, folder, file name, dimensions, file size, camera,
  and exposure (aperture, shutter, ISO, focal length) read from EXIF.
- **Videos play inside the app**: tap one and it plays full screen on the
  phone's own codecs. Pause, Resume and Stop are words, not a media-controller
  bar. "Open in..." hands it to another app if you prefer.
- **Delete with a way back**: Delete moves items to the system bin through
  Android's own consent dialog. They stay in Recently deleted for 30 days, where
  you can Restore or Erase. Only erasing for good asks you to confirm.
- **Select and share**: select any number of items, then Share or Delete. Big
  selections are sent in batches of 500, because Android's request size is
  capped. Sharing stops at 200 items for the same reason, and says so.
- **Favourites**: kept on the phone in a small preferences file. No account.
- **Volume keys turn pages**: volume down scrolls one screen with no animation,
  volume up goes back. In the viewer they move one photo. While a video plays
  or a sheet is open they go back to being volume keys.

## Designed for e-ink

- No animation or crossfade anywhere, and no press highlights. Sheets are drawn
  by hand without transitions.
- Words instead of icons. A disabled button looks the same as a quiet one on
  e-ink, so buttons that can't be used are hidden rather than greyed out.
- Text is never lighter than `#777777`, because the HiBreak's text enhancement
  turns paler greys into an outline. Hairlines use `#B0B0B0`, the lightest grey
  that still draws as a line.
- Literata for headings and dates, Atkinson Hyperlegible for labels.
- Thumbnails come from Android's own thumbnail cache instead of decoding every
  original. Images use RGB565, which halves memory and loses nothing a greyscale
  screen can show.
- Zooming past 1.5x loads a larger copy (up to 3072 px) for the photo in front
  only, and lets go of it when you zoom out or swipe away.
- Back peels one layer at a time: sheet, Info, viewer, selection, album, tab.

## Install

There is no release yet, so build it first (below), then:

1. Enable USB debugging on the phone (Settings, About, tap Build number 7 times,
   then Developer options, USB debugging).
2. `adb install -r app/build/outputs/apk/debug/app-debug.apk`
3. On first launch, allow access to photos and videos. On Android 14 and later,
   "Select photos" works too: the app shows a note that it can only see what you
   picked, with a Choose button to change that.

Needs Android 12 (API 31) or later.

## Build from source

You need JDK 17 and the Android SDK. Then:

```bash
./gradlew assembleDebug
```

No Google services, no proprietary dependencies.

## Privacy

- **No network permission.** The manifest asks only for read access to your
  photos and videos. CalmPhotos cannot transmit anything.
- No analytics, no telemetry, no crash reporting.
- Nothing leaves the phone unless you tap Share.

## How it's built

Kotlin and Jetpack Compose, single activity, about 3,300 lines. Photos and
videos are read straight from Android's media store, and the list refreshes when
the store changes (a new screenshot, a deletion). Images load through Coil, with
a custom fetcher for thumbnails. Favourites and grid width live in DataStore.

| Path | What is in it |
|---|---|
| `app/src/main/kotlin/com/calmphotos/` | `MainActivity` (permissions, volume keys) and the `Application` class (image loader, fonts) |
| `.../data/` | Media store queries, trash and delete requests, thumbnail fetcher, preferences |
| `.../edit/` | What an edit is (crop, turn, mirror, light), and reading, applying and saving one |
| `.../ui/` | Screens: photo wall, albums, viewer, editor, and the e-ink theme and shared "words" |
| `app/src/test/` | Unit tests for the crop and light maths: `./gradlew test` |
| `app/src/main/assets/fonts/` | Literata and Atkinson Hyperlegible |

## Licence

MIT. See [LICENSE](LICENSE).
