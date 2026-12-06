# My Travel Diary 3D

> **New 2.5.1** Travel videos open at dawn with your trip title and dates. A lantern lights up the closing scene as your trip duration, distance and memory count appear.

> **New 2.5.0**: Adds **Travel Shelf** cross-trip search (filtering by year, notes, favorite photos, and videos, plus up to 12-chapter HTML photo collections), **camera-only gap transitions** (preserving accumulated distance without synthetic paths), and **destination time-zone calendar accuracy** during playback and video export.

> **New 2.4.0**: Adds **editable Photo Books with PDF export** and standalone **offline HTML Photo Exhibitions** (up to 12 chapters).

> New 2.1.0 adds batch media backups, restore previews, persistent foreground jobs, media placement, video clips with audio mixing, 3D camera/quality settings, and optional Wi-Fi update downloads. [Feature guide (Korean)](docs/ENHANCEMENTS_2_1.md) · [Migration](docs/SIDE_BY_SIDE_MIGRATION.md) · [Release workflow](docs/IN_APP_UPDATES.md) · [Portable media limits](docs/PORTABLE_MEMORIES.md)

**[한국어](README.md)** · **English**

### Watch your travels come to life again.

The roads you followed. The photos you took along the way. **My Travel Diary 3D** brings your Google Maps Timeline history and phone photos together in an **animated 3D travel diary and a video you can share**.

A little car climbing a mountain road, a plane crossing the sky, a pause to enjoy a favorite photo. Rediscover your trip, one moment at a time.

**[📥 Download for Android](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/latest)** · **[First-time user guide](docs/INSTALLATION_3D.en.md)** · **[Feedback & issues](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)**

Android 8.0+ · Phones & tablets · Current public version: **2.5.1 New**

<img src="docs/verification-3d/rc12-controls-landscape.png" width="960" alt="Grand Canyon demo playing in landscape fullscreen, with a toy car and route over 3D terrain, a date display, and compact playback controls." />

*The Grand Canyon demo running in the app. It uses real terrain with an illustrative route created for the demo.*

## Your trip, with a little more life

- **Make the journey part of the memory.** Cars, trains, planes, boats, and other travel modes become playful 3D characters. Hills and bouncy movement add personality to the ride.
- **Remember the place behind each photo.** Browse visits and photos by day. Photos keep their original proportions, and the journey briefly pauses to show photos taken on the move.
- **Let the app choose—or pick your own favorites.** Automatic photo analysis selects moments for your story. You can choose representative photos yourself, and saved selections are reused when you reopen the trip.
- **Enjoy the view, then jump to any moment.** Watch in fullscreen or landscape, check elapsed and total time, seek, or change speed. Controls fade away while playing and return with a tap.
- **Turn your trip into a video.** Create an MP4 with colorful opening and closing cards, your route, photos, and optional music. Save a portrait or landscape video and share it with family and friends.
- **Photo books, PDFs & offline exhibitions.** Edit chapter titles, captions, and cover photos to export a printable **Photo Book PDF**, or select up to 12 chapters to generate a self-contained **offline HTML Photo Exhibition**.
- **Search across your entire archive.** Sort trips by name, creation order, or date, and use **Travel Shelf** to search places, dates, notes, and filenames across all trips with year and media filters.

## See it in action

| Your travel collection | Fullscreen journey playback | An exported video's opening card |
| :---: | :---: | :---: |
| <img src="docs/verification-3d/rc10-signed-home.png" width="260" alt="Trip list sorted by name, with distance, photo count, and visit records on each card." /> | <img src="docs/verification-3d/rc12-controls-portrait.png" width="260" alt="Portrait fullscreen showing the Canyon route, a toy car, the date, and compact playback controls." /> | <img src="docs/verification-3d/rc10-encoded-cover.png" width="260" alt="A frame from an exported MP4: a trip title on a purple opening card with gold trim and confetti." /> |

*Actual app screens and an exported video frame using example trips. Some labels in these screenshots are Korean. Layout and fonts may vary with device settings.*

### Leave the controls behind. Enjoy the journey.

After about three seconds without interaction, playback controls fade away. Tap the map once to bring them back. They stay visible while paused or while you move the seek bar. On wide landscape screens, they fit into one compact row.

<img src="docs/verification-3d/rc12-controls-hidden.png" width="280" alt="Fullscreen playback with the controls automatically hidden, leaving more room for the map, car, and date." />

## Try a trip before importing anything

You do not need personal location history or photos to try the demo.

1. Install the app and tap **+ New Travel Story**.
2. Choose **Try Grand Canyon 3D • illustrative route**.
3. Tap **▶ inside the map** to start. Use the fullscreen button on the playback controls for a bigger view.

## Create a trip → relive it → keep it as a video

### 1. Choose your travel history and dates

Have a **JSON file exported from Google Maps Timeline** and your **trip photos on your phone** ready. JSON is simply the file containing your location history; you do not need to open or edit it.

**Get the JSON file — on Galaxy and other Android devices**

1. On the phone holding your travel history, open **Settings**.
2. Go to **Location → Location services → Timeline**.
3. Choose **Export Timeline data → Continue**.
4. Save to an easy-to-find folder such as **Downloads**, and wait for export to finish.
5. In My Travel Diary 3D, choose **+ New Travel Story → Choose Timeline JSON File** and select the **`.json` file** you just saved.

Menu names can vary by device. For missing menus or empty history, see [preparation and troubleshooting](docs/INSTALLATION_3D.en.md#timeline-export). The export steps follow [Google's official instructions](https://support.google.com/maps/answer/6258979?co=GENIE.Platform%3DAndroid&hl=en).

**No need to zip or upload your photos.** Keep the original trip photos on your phone, then tap **Enable** on the new-trip screen to allow photo access. If you allow only selected photos, only those can be included. Download any photos stored only in Google Photos or another cloud service to your device first.

Choose **+ New Travel Story → Choose Timeline JSON File**, give the trip a name, and select the first and last days on the calendar. Allow access to the photos you want to use, then tap **Reconstruct Travel Story**. Progress and estimated time remaining appear during preparation.

### 2. Follow your memories along the route

Open a trip card and press play on the map. North stays at the top while the view follows your journey and automatically adjusts its scale. The date and trip day stay on screen.

Tap a photo to view it, then choose **Use as Representative Photo** to feature a favorite. Use **사진 다시 고르기** (“Choose photos again”) to refresh automatic selections.

### 3. Make a video your way

Tap **▶ to the right of the trip title** to open video export. This is separate from the play button inside the map.

Choose the story length, portrait or landscape, resolution, and music, then tap **Create Travel Video**. When it is ready, use **Play Preview**, **Save Video** to save to your gallery, or **Share**.

| What you want | Suggested setting |
| --- | --- |
| Watch or share vertically on a phone | Portrait 9:16 |
| Watch on a tablet or wider screen | Landscape 16:9 |
| Make your first video | Standard Story + 720p |
| Keep a sharper version | 1080p — may fall back to 720p on some devices |

**[Full guide: installation, photos, map settings, and backups →](docs/INSTALLATION_3D.en.md)**

## Common questions

**Can I delete the original photos and still see them in my trip?**

In the New app, use **사진 보관·백업 → 사진·동영상 모두 앱에 보관** to keep local copies. Successfully copied media remain available without gallery originals. Uncopied media still need the originals and permission. Permanently deleting the trip from Trash or uninstalling the app deletes its copies; export a photo-inclusive backup before changing phones. Saved MP4s remain independent. Older releases of the original app do not include this storage feature.

**Do I need an internet connection?**

A basic map is included. Preparing street detail, place labels, and terrain for new areas needs internet access. Saved maps and terrain can be reused, but the app does not include detailed offline maps of the whole world. Video export uses maps already available on your phone and falls back to the basic map where detail is missing.

**Does it work on phones and tablets?**

The layout adapts to Android phones and tablets. Both live journeys and saved videos support fullscreen and landscape viewing. This is currently a prerelease; playback performance and export time vary by device. There is no iPhone app.

**Are my photos and location history uploaded?**

Trip processing, photo analysis, and video creation happen on your phone. The app does not upload your original photos or Timeline file. Map and terrain requests use the network, and the photo-analysis SDK may send usage diagnostics. See [privacy and data handling](docs/PRIVACY_3D.md).

## Creator & project

**Hyeokjae Kwon, M.D., Ph.D.**

[Website](https://hyeokjaekwon26.github.io/) · [GitHub](https://github.com/HyeokjaeKwon26)

The project began with [My Travel Diary](https://github.com/HyeokjaeKwon26/My-Travel-Diary) and continues with **My Travel Diary 3D**, bringing terrain and animated characters to your travel memories. The 3D edition is a separate app and can be installed alongside the original 2D version.

## Disclaimer · Before you use the app

- **This app is for reliving trips.** Maps, elevations, place names, and detected travel modes can be inaccurate. Gap connections and character movements include estimates and artistic effects. Do not use them for navigation or as proof of an exact location.
- **Keep your originals and backups.** Saved selections and JSON backups do not include media files. Optional app-owned copies are removed when the trip is permanently deleted from Trash or the app is uninstalled. Keep a photo-inclusive ZIP backup outside the app.
- **Review videos before sharing.** Generalizing place names does not hide routes, map labels, or private information inside photos. Map and terrain requests can use network data.
- **This is a prerelease.** Playback and export performance vary by device. Warranty and liability terms are in sections 15–17 of the [AGPL-3.0 license](LICENSE).

**[Full Disclaimer — English / 한국어](DISCLAIMER.md#english)** · **[Privacy and data handling](docs/PRIVACY_3D.md)**

---

### More to explore

**[Installation & user guide](docs/INSTALLATION_3D.en.md)** · **[Downloads & release news](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases)** · **[Feedback & issues](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)**

Maps: © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), Natural Earth. Sources and licenses: [terrain](docs/TERRAIN_PACKS.md) · [music](docs/MUSIC_LICENSES.md) · [AGPL-3.0](LICENSE).

For build instructions and technical details, see the **[developer guide](docs/DEVELOPMENT.md)**.
