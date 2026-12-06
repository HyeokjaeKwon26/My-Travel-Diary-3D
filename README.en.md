# My Travel Diary 3D

[한국어](README.md) · **English** · Android 8.0+ · **3D New 2.6.1**

Turn your Google Maps Timeline and phone photos into a travel diary. Follow a little car around a canyon in 3D, then save the trip as a film or a photo book.

**[Download APK](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v2.6.1/My-Travel-Diary-3D-New-2.6.1.apk)** · [2.6.1 release notes](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/tag/v2.6.1) · [Installation guide](docs/INSTALLATION_3D.en.md) · [Report an issue](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)

<img src="docs/screenshots/2.6.1/canyon.png" width="960" alt="Landscape playback of the Grand Canyon demo with a car on the 3D terrain" />

*Fullscreen playback of the illustrative Grand Canyon route in the 2.6.1 app.*

## Choose a trip title in 2.6.1

Name the same trip **Boston to Niagara Falls** to highlight the route, or **Summer in Niagara Falls** to remember the season. The subtitle draws on the places you visited, how long you traveled and how you got around.

| Diary | English title suggestions | Photo book |
| :---: | :---: | :---: |
| <img src="docs/screenshots/2.6.1/diary.png" width="280" alt="The sample diary with the title editor below the map" /> | <img src="docs/screenshots/2.6.1/title-en.png" width="280" alt="Summer in Niagara Falls selected with its automatic subtitle" /> | <img src="docs/screenshots/2.6.1/book-page.png" width="280" alt="The Boston Back Bay chapter with the trip subtitle above it" /> |

These screenshots use the built-in **Boston & Niagara** sample in 2.6.1. Suggestions run offline on the device. The language switch changes the suggestions and automatic subtitle. The editor controls remain in Korean.

1. Leave the title suggestion checkbox on when importing a trip. For a saved trip, tap its title or **여행 제목 추천 · 부제 편집** below the map.
2. Choose **한국어** or **English**. Tap **다른 추천 보기** to cycle through three sets of six suggestions per language. When a region is unknown, the app can use the dates and duration.
3. Type your own subtitle, hide it with **부제 숨기기**, or return to **자동 생성** for an automatic subtitle.
4. Tap **저장** to update the trip list, photo book and the opening and closing scenes of future exports. A custom photo book cover title stays in place.

## From map to film

| Opening | Route | Closing |
| :---: | :---: | :---: |
| <img src="docs/screenshots/2.6.1/opening.png" width="280" alt="Trip title, subtitle and date at dawn" /> | <img src="docs/screenshots/2.6.1/route.png" width="280" alt="The car following the route on the 3D map" /> | <img src="docs/screenshots/2.6.1/closing.png" width="280" alt="Night scene with the trip duration, distance and memory count" /> |

Three frames from an **MP4 exported by the app** using a sample route from New York City to Erie. The map changes color with local time. This release fixes car drift on long routes. Across gaps in the recording, only the camera moves.

Search across trips by place or note in **여행 서재** (Travel Shelf). Edit chapter titles and notes for a PDF photo book, or select up to 12 chapters across trips for an offline HTML exhibition.

## Installation and updates

If you already use **3D New**, keep it installed. With startup checks enabled, the app looks for a new version when you open it online. Android asks you to confirm installation. If you use the original app, read the [migration guide](docs/SIDE_BY_SIDE_MIGRATION.md) first. Keep a ZIP backup with media outside the app.

## Try a trip before importing anything

Try **Generate Sample Demo Trip (Boston & Niagara)** for the photo book shown above, or follow these steps to explore the Grand Canyon. Both demos work without personal location history or photos.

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

Choose **+ New Travel Story → Choose Timeline JSON File**, optionally name the trip, and select the first and last days on the calendar. Allow access to the photos you want to use, then tap **Reconstruct Travel Story**. Progress and estimated time remaining appear during preparation.

### 2. Follow your memories along the route

Open a trip card and press play on the map. North stays at the top while the view follows your journey and automatically adjusts its scale. The date and trip day stay on screen.

Tap a photo to view it, then choose **Use as Representative Photo** to feature a favorite. Use **사진 다시 고르기** (“Choose photos again”) to refresh automatic selections.

### 3. Export your video

Tap **▶ to the right of the trip title** to open video export. This is separate from the play button inside the map.

Choose the story length, portrait or landscape, resolution, and music, then tap **Create Travel Video**. When it is ready, use **Play Preview**, **Save Video** to save to your gallery, or **Share**.

<img src="docs/screenshots/2.6.1/export.png" width="300" alt="Export settings for resolution, orientation and story length" />

| What you want | Suggested setting |
| --- | --- |
| Watch or share vertically on a phone | Portrait 9:16 |
| Watch on a tablet or wider screen | Landscape 16:9 |
| Make your first video | Standard Story + 720p |
| Keep a sharper version | 1080p — may fall back to 720p on some devices |

**[Full guide: installation, photos, map settings, and backups →](docs/INSTALLATION_3D.en.md)**

## Common questions

**Can I delete the original photos and still see them in my trip?**

In the New app, use **사진 보관·백업 → 사진·동영상 모두 앱에 보관** to keep local copies. Successfully copied media remain available without gallery originals. Uncopied media still need the originals and permission. Permanently deleting the trip from Trash or uninstalling the app deletes its copies. Export a photo-inclusive backup before changing phones. Saved MP4s remain independent. Older releases of the original app do not include this storage feature.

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
