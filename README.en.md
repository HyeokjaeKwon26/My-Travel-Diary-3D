# My Travel Diary 3D

[한국어](README.md) · **English** · Android 8.0+ · **7.0.0**

Build a travel diary from your phone's photos or Google Maps Timeline. Replay a route on 3D terrain, then gather photos from several trips into a PDF or a short film with music.

**[Download the Android APK](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v7.0.0/My-Travel-Diary-3D-7.0.0.apk)** · [What's new in 7.0.0](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/tag/v7.0.0) · [Installation and user guide](docs/INSTALLATION_3D.en.md) · [Report an issue](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)

<img src="docs/screenshots/7.0.0/playback.png" width="950" alt="Playback on the Grand Canyon sample route" />

*The 7.0.0 renderer draws the Grand Canyon example above. The phone screenshots below show the signed Android release running on an emulator.*

## Place names and streets in 7.0.0

Open an existing trip to see regional and local names on the default map. You can keep your current photo selection.

1. Open **오프라인 지도** in map settings or movie setup.
2. Tap **지도 받기** to save [coastlines, lakes and rivers](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/tag/charts-v1.0.0). **준비 완료** refers to these regional files.
3. For streets and buildings, tap **경로 상세 지도 저장**, review the notice and select **동의하고 상세 지도 받기**. The app saves additional detail around stops and along selected stretches of the journey.

<table>
<tr><th>Offline maps</th><th>Saved route detail</th><th>Offline replay</th></tr>
<tr><td width="33%"><img src="docs/screenshots/7.0.0/coast.png" width="300" alt="Offline maps" /></td><td width="33%"><img src="docs/screenshots/7.0.0/pack.png" width="300" alt="Saved route detail" /></td><td width="33%"><img src="docs/screenshots/7.0.0/coastalplaying.png" width="300" alt="Offline replay" /></td></tr>
</table>

The default map and five themes use the same saved data for playback and export. The app selects up to 96 tiles per trip. Some sections of long routes may have only the built-in map. Pinned street tiles use up to 128 MiB across trips.

[OpenFreeMap](https://openfreemap.org/) receives your IP address and the requested tile coordinates, which may reveal your route. **인터넷 상세 지도** is a separate option for exploring the visible area while paused.

[Compare the results with 6.0.0](docs/VERIFICATION_7_0.md)

## Start with photographs

Choose photos or a Timeline file when starting a trip. Photo imports group images by capture date and connect known GPS locations into an estimated path. You can use the local time zone at the capture location when the photo lacks an offset. Two sample trips are available at the bottom of the import screen.

<table>
<tr><th>Library</th><th>New trip</th><th>Diary</th></tr>
<tr><td width="33%"><img src="docs/screenshots/7.0.0/home.png" width="300" alt="Library" /></td><td width="33%"><img src="docs/screenshots/7.0.0/import.png" width="300" alt="New trip" /></td><td width="33%"><img src="docs/screenshots/7.0.0/journal.png" width="300" alt="Diary" /></td></tr>
</table>

## Look back on a year of travel

Open the atlas, select a year and open the annual highlights. The film starts a chapter when the trip or month changes. Arrange the first four photos for a poster, preview the crop and save a 1440 × 1800 PNG.

<table>
<tr><th>World atlas</th><th>Annual selection</th><th>Poster preview</th></tr>
<tr><td width="33%"><img src="docs/screenshots/7.0.0/globe.png" width="300" alt="World atlas" /></td><td width="33%"><img src="docs/screenshots/7.0.0/album.png" width="300" alt="Annual selection" /></td><td width="33%"><img src="docs/screenshots/7.0.0/poster.png" width="300" alt="Poster preview" /></td></tr>
</table>

The retrospective uses local photo classifications and trip statistics. Edit a photo-based draft or a monthly account, check the categories and save your text. This feature does not send photographs to an external AI service.

<table>
<tr><th>Year in review</th><th>Photo recap</th><th>Monthly notes</th></tr>
<tr><td width="33%"><img src="docs/screenshots/7.0.0/year.png" width="300" alt="Year in review" /></td><td width="33%"><img src="docs/screenshots/7.0.0/memoir.png" width="300" alt="Photo recap" /></td><td width="33%"><img src="docs/screenshots/7.0.0/months.png" width="300" alt="Monthly notes" /></td></tr>
</table>

## Find photos missing from an existing trip

Open **사진 다시 고르기** in the diary for all three options. **작업** in the library also offers standard reanalysis and full reconstruction.

| Option | What happens |
| --- | --- |
| 빠른 재추천 | Reselects photos using models already available on the device. |
| 일반 재분석 | Reanalyzes registered media and refreshes recommendations for each film length. |
| 전체 재구성 | Searches accessible gallery photos from the trip dates and proposes changes for review. |

Standard reanalysis can download regional models. Confirm the changes you want to apply. Your notes and manual cover choices stay in place. You can undo the most recent analysis if its result has not changed.

<table>
<tr><th>Tasks</th><th>Photo review</th><th>Backup and restore</th></tr>
<tr><td width="33%"><img src="docs/screenshots/7.0.0/tasks.png" width="300" alt="Tasks" /></td><td width="33%"><img src="docs/screenshots/7.0.0/modes.png" width="300" alt="Photo review" /></td><td width="33%"><img src="docs/screenshots/7.0.0/backup.png" width="300" alt="Backup and restore" /></td></tr>
</table>

## From the map to a movie

In 3D the playback surface keeps its size as terrain rendering resolution changes. In movie setup, **지도 준비 상태** checks cached street detail at up to five points per segment.

<table>
<tr><th>Map settings</th><th>Map themes</th><th>Film settings</th></tr>
<tr><td width="33%"><img src="docs/screenshots/7.0.0/settings.png" width="300" alt="Map settings" /></td><td width="33%"><img src="docs/screenshots/7.0.0/themes.png" width="300" alt="Map themes" /></td><td width="33%"><img src="docs/screenshots/7.0.0/export.png" width="300" alt="Film settings" /></td></tr>
</table>

Photo cuts can follow musical accents in the built-in score. The adjustment is limited to 0.18 seconds. Video clips and durations you set yourself stay unchanged.

<table>
<tr><th>Scene editor</th><th>Music and motion</th><th>Location review</th></tr>
<tr><td width="33%"><img src="docs/screenshots/7.0.0/editor.png" width="300" alt="Scene editor" /></td><td width="33%"><img src="docs/screenshots/7.0.0/motion.png" width="300" alt="Music and motion" /></td><td width="33%"><img src="docs/screenshots/7.0.0/public.png" width="300" alt="Location review" /></td></tr>
</table>

The protected photo editor excludes images around the start, end, home, work and stops you choose. Set the radius to 500 m, 1 km or 2 km. Videos and photos without confirmed GPS stay out. The protected edition omits maps and place names. Check visible faces and signs yourself.

## Backups and storage

Review backup status in the library. A dedicated folder can hold a large trip in verified pieces. Repeat backups reuse matching pieces. Keep the entire folder together. These archives are unencrypted and can include photos and locations.

<table>
<tr><th>Folder backup</th><th>Finished films</th><th>About this build</th></tr>
<tr><td width="33%"><img src="docs/screenshots/7.0.0/folder.png" width="300" alt="Folder backup" /></td><td width="33%"><img src="docs/screenshots/7.0.0/storage.png" width="300" alt="Finished films" /></td><td width="33%"><img src="docs/screenshots/7.0.0/about.png" width="300" alt="About this build" /></td></tr>
</table>

[7.0.0 verification notes](docs/VERIFICATION_7_0.md)

## Install or update

**Install the 3D APK over your existing 3D installation.** First save a ZIP backup with media outside the app. JSON does not include the original photo and video files. If you use the original legacy app, follow the [migration guide](docs/SIDE_BY_SIDE_MIGRATION.md).

With **앱 실행 시 업데이트 확인** enabled, the app checks for updates when you open it online. If no prompt appears, choose **ⓘ → 업데이트 확인** at the top of the library. Tap **업데이트 다운로드** to download, then **설치** and approve the installation in Android.

## Creator & project

**Hyeokjae Kwon, M.D., Ph.D.**

[Website](https://hyeokjaekwon26.github.io/) · [GitHub](https://github.com/HyeokjaeKwon26)

The project began with [My Travel Diary](https://github.com/HyeokjaeKwon26/My-Travel-Diary) and continues with **My Travel Diary 3D**, bringing terrain and animated characters to your travel memories. The 3D edition is a separate app and can be installed alongside the original 2D version.

## Disclaimer · Before you use the app

- **This app is for reliving trips.** Maps, elevations, place names, and detected travel modes can be inaccurate. Gap connections and character movements include estimates and artistic effects. Do not use them for navigation or as proof of an exact location.
- **Keep your originals and backups.** Saved selections and JSON backups do not include media files. Optional app-owned copies are removed when the trip is permanently deleted from Trash or the app is uninstalled. Keep a photo-inclusive ZIP backup outside the app.
- **Review videos before sharing.** Generalizing place names does not hide routes, map labels, or private information inside photos. Map and terrain requests can use network data.
- **Playback and export performance vary by device.** Warranty and liability terms are in sections 15–17 of the [AGPL-3.0 license](LICENSE).

**[Full Disclaimer · English / 한국어](DISCLAIMER.md#english)** · **[Privacy and data handling](docs/PRIVACY_3D.md)**

---

### More to explore

**[Installation & user guide](docs/INSTALLATION_3D.en.md)** · **[Downloads & release news](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases)** · **[Feedback & issues](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)**

Map data by © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), Natural Earth, [GSHHG](https://www.soest.hawaii.edu/pwessel/gshhg/), [OpenFreeMap](https://openfreemap.org/) and [GeoNames](https://www.geonames.org/export/). [terrain](docs/TERRAIN_PACKS.md) · [music](docs/MUSIC_LICENSES.md) · [AGPL-3.0](LICENSE).

For build instructions and technical details, see the **[developer guide](docs/DEVELOPMENT.md)**.

Scenery uses [MODIS land cover, climate normals from Beck et al. and NOAA elevation data](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps#data-credits-and-limitations). See [data processing and licensing](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/blob/main/LANDCOVER.md).

Optional landmark recognition uses regional [Google Landmarks v1](https://www.kaggle.com/models/google/landmarks/tfLite) models. [Place data and model credits](app/src/main/assets/place_sources.txt)
