# My Travel Diary 3D

[한국어](README.md) · **English** · Android 8.0+ · **24.0.1**

Build a travel diary from your phone's photos or Google Maps Timeline. Replay a route on 3D terrain, then gather photos from several trips into a PDF or a short film with music.

**[Universal APK](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v24.0.1/My-Travel-Diary-3D-24.0.1-universal.apk)** · [ARM64 APK](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v24.0.1/My-Travel-Diary-3D-24.0.1-arm64-v8a.apk) · [Release notes](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/tag/v24.0.1) · [User guide](docs/INSTALLATION_3D.en.md) · [Report an issue](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)

<table>
<tr><th>New York Harbor</th><th>Manhattan</th><th>Seoul</th><th>New York State</th></tr>
<tr><td valign="top"><img src="docs/screenshots/24.0.1/harbor.png" width="225" alt="3D · New York Harbor" /></td><td valign="top"><img src="docs/screenshots/24.0.1/manhattan.png" width="225" alt="3D · Manhattan" /></td><td valign="top"><img src="docs/screenshots/24.0.1/seoul.png" width="225" alt="3D · Seoul" /></td><td valign="top"><img src="docs/screenshots/24.0.1/regional.png" width="225" alt="3D · New York State" /></td></tr>
</table>

*Offline replay of four test routes in 3D 24.0.1. The harbor view shows the ferry five seconds into playback. The tilted 3D camera shows a wider stretch of the harbor, with the regional map filling the frame.*

## What changed in 24.0.1

Detailed streets used to appear in a sharp rectangle over a less detailed map. Replay and video export now use **the most detailed map that covers the entire view**. The 3D camera checks all four corners, including the more distant streets at the top of a tilted view.

- **Save nearby streets over Wi-Fi.** Open a diary and stop playback. On unmetered Wi-Fi the app prioritizes areas around the start of the route and walking sections. Completed downloads survive a lost connection.
- **Keep the centre of the map in memory.** On phones with limited memory, loading nearby areas could push the centre out of the cache. This release keeps it available as you zoom in.
- **Keep your existing diaries.** To make a movie with the new map, wait for the download to finish and export again. Previously saved MP4s stay unchanged.

If part of the view lacks street data, the entire map may show fewer buildings and side streets. The app includes parts of Manhattan and central Seoul. Detail elsewhere depends on maps saved on your device.

To disable automatic downloads, open **오프라인 준비 → Wi-Fi에서 경로 지도 자동 저장**. The app respects an earlier opt-out. [OpenFreeMap](https://openfreemap.org/) receives requested tile coordinates and your IP address, which together can reveal your route.

<table>
<tr><th>Replay themes</th><th>Export themes</th><th>Exported frame</th></tr>
<tr><td valign="top"><img src="docs/screenshots/24.0.1/replay-theme.png" width="300" alt="3D · Replay themes" /></td><td valign="top"><img src="docs/screenshots/24.0.1/movie-theme.png" width="300" alt="3D · Export themes" /></td><td valign="top"><img src="docs/screenshots/24.0.1/movie-frame.png" width="300" alt="3D · Exported frame" /></td></tr>
</table>

[Map tests and limitations](docs/verification-24.0.1.md) · [Map data](docs/STREET_DETAIL.md)

![3D · Grand Canyon](docs/screenshots/24.0.1/canyon.png)

## Starting a trip

Tap **새 여행** to start from photos, import a timeline or restore a backup. The screenshots use test journeys. You can still open sample trips saved in older versions.

## Map labels during playback

The map leaves room for the info button and map credits as the playback controls move. Tap **ⓘ** to check the map sources. Close the panel to return to the same point in the trip. Your saved route and exported videos stay the same.

<table>
<tr><th>Boston during replay</th><th>Automatic and edited names</th><th>Map sources</th></tr>
<tr><td valign="top"><img src="docs/screenshots/24.0.1/labels.png" width="300" alt="3D · Boston route" /></td><td valign="top"><img src="docs/screenshots/24.0.1/place-check.png" width="300" alt="3D · Stop list with Cambridge" /></td><td valign="top"><img src="docs/screenshots/24.0.1/sources.png" width="300" alt="3D · Map credits" /></td></tr>
</table>

<table>
<tr><th width="33%">Trip library</th><th width="33%">Travel diary</th><th width="33%">Video settings</th></tr>
<tr><td valign="top"><img src="docs/screenshots/24.0.1/home.png" width="300" alt="Trip library" /></td><td valign="top"><img src="docs/screenshots/24.0.1/diary.png" width="300" alt="Travel diary" /></td><td valign="top"><img src="docs/screenshots/24.0.1/export.png" width="300" alt="Video settings" /></td></tr>
</table>

Keep the existing 3D app installed. Open it online with startup checks enabled, or tap **업데이트 확인** in the library to check manually.

## Review a saved route

- **Review a saved route.** In the diary, choose **경로·사진 관리 → 타임라인 다시 분석** and open the original Timeline JSON. Compare distances and travel modes before you tap **경로 적용**. Use **분석 전 경로로 되돌리기** in the same menu to restore the previous route.
- **Follow connected roads and paths.** For nearby fixes, the app looks for a connected road, rail line, footpath or ferry route on the saved map. It checks direction and bridge or tunnel levels. When several routes fit equally well it keeps the recorded line. A sudden jump and immediate return are checked against travel speed and location uncertainty.
- **Long trips.** In **오프라인 지도 → 여행 경로 상세 지도**, use **긴 여행 지도 이어받기** to run up to six passes over unmetered Wi-Fi.

<img src="docs/screenshots/24.0.1/repair.png" width="340" alt="Separate controls for route review and photo selection in a saved diary" />

Review leaves your notes, visits and photos in place. It skips manual edits, mismatched intervals and splits that could break photo links. Map-based adjustments affect replay and export only. Sparse GPS records may still differ from the path you took.

Open an existing diary to use these changes. Let the map finish saving before you start playback or make a film. Export takes a local snapshot, so a download cannot change the map halfway through a scene. Export again to update an older MP4. Check the beginning and end of your trip before sharing it.

<details>
<summary>Find the Wi-Fi switch for detailed maps</summary>

The route switch is under **여행 경로 상세 지도**. The upper switch controls river data.

<img src="docs/screenshots/24.0.1/precision.png" width="340" alt="3D · Find the Wi-Fi switch for detailed maps" />

</details>

## Find a stop during replay

The heading appears at the top centre on wide screens and at the top left in portrait mode. At stops, your edits take priority. Travel directions come from visits recorded that day. **인근** means “nearby.” A nearby town is a reference point and never creates a visit in your diary.

<table>
<tr><th width="33%">Place and route</th><th width="33%">Day view</th><th width="33%">Entire trip</th></tr>
<tr><td valign="top"><img src="docs/screenshots/24.0.1/playback.png" width="300" alt="3D Place and route" /></td><td valign="top"><img src="docs/screenshots/24.0.1/directory.png" width="300" alt="3D Day view" /></td><td valign="top"><img src="docs/screenshots/24.0.1/whole.png" width="300" alt="3D Entire trip" /></td></tr>
</table>

1. Tap the **date** at the top right for the day's route and stops. Gold marks your position. Dotted lines indicate estimated routes.
2. Tap **전체 경로 보기** to see the entire trip. Choose an entry to replay from that scene. Gaps in the recording have no inferred place names.

[Map data and resolution](docs/earth-surface.md) · [Earlier regression tests](docs/validation/15.0.2/README.md)

## Create a diary

Open **새 여행** to import photos or a Google Maps Timeline file. To bring back an existing diary, select **백업 복원**. With photos alone, the app groups shots by date and connects known GPS locations into an estimated route. If a photo lacks a time offset, you can use the time zone where you took it.

Once you save the trip, you can open the map and diary while the app picks photos for playback and each film length. The first pass uses landmark models already on your phone. If analysis stops, choose **작업 → 완료된 항목 유지하고 다시 시작**. For a library-wide analysis, use **이어하기** in the library.

In **여정 편집**, hide a stop or merge it with the previous stop on the same day. Preview the route before saving it. You can restore the original route with **원본 경로로 되돌리기**. Photos stay in the diary.

## Choose photos again or find missing shots

Open **경로·사진 관리** in the diary to see which results the app can reuse. For standard reanalysis or a new search of your gallery, open **작업 → 여행별 경로·사진 관리** in the library.

| Option | What happens |
| --- | --- |
| 사진만 다시 고르기 | Ranks photos from saved results without opening originals or downloading models. |
| 명소만 추가 확인 | Checks eligible photos for landmarks and reuses face and scene results. |
| 모델을 받지 않고 분석 | Checks photos using only installed models. |
| 일반 재분석 | Reuses valid results, checks new or edited photos and refreshes each film length. |
| 정밀 분석 | Runs the detailed checks on photos that previously received a quick scan. |
| 전체 재구성 | Searches accessible gallery photos from the trip dates and proposes changes for review. |

Standard and detailed analysis can download regional models (about 23–51 MB each). Confirm the changes you want to apply. Your notes and manual cover choices stay in place. You can undo the most recent analysis if its result has not changed.

## From the map to a movie

In 3D the playback surface keeps its size as terrain rendering resolution changes. In movie setup, **상세 지도 저장 상태** checks cached street detail at up to five points per segment.

Before exporting, check the estimated file size and access to the originals. Use **내 스타일 저장** to save your usual settings.

In a photo book or exhibition, enable place names and the map to connect stops in order. The summary rounds coordinates and skips detected private places. Review your photos and captions before sharing.

In **장면 편집 → 여행 검토**, tap a gold marker to inspect a scene. Preview the suggested timing before you save. The app keeps durations you set yourself. The optional **사진책에도 반영** setting updates automatically arranged pages, up to three photos per day.

Photo cuts can follow musical accents in the built-in score. The adjustment is limited to 0.18 seconds. Video clips and durations you set yourself stay unchanged.

Use **위치 없는 화보 · PDF/PNG** in the diary to choose protected places and review photos for print. These choices do not change your video.

## Save place names and streets for offline replay

The app includes a [Natural Earth](https://www.naturalearthdata.com/about/terms-of-use/) index of administrative regions, ports, seas, lakes, rivers and selected roads. Coverage varies by region and scale. A road name on the map does not confirm which road you drove on. In 3D, the app checks the loaded terrain to avoid placing names behind ridges.

Open **오프라인 준비 → 한 번에 준비** to save available media and regional data. Street detail is included where available. You can also save maps separately.

1. Open **오프라인 지도** in map settings or movie setup.
2. From 17.0.0, shorelines and lakes are included. Tap **지도 받기** to save [detailed river data](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/tag/charts-v1.0.0).
3. For streets and buildings, tap **경로 상세 지도 저장**, review the notice and select **동의하고 상세 지도 받기**. The app saves additional detail around stops and along selected stretches of the journey.

Replay and video export use the same saved map data. The app plans for up to 1,024 tiles per trip. Some sections of long routes may have only the built-in map. A pass saves up to 192 tiles and 24 MiB. Pinned street tiles use up to 128 MiB across trips, with up to 24 MiB of disposable images for playback.

Downloading street detail sends your IP address and tile coordinates to [OpenFreeMap](https://openfreemap.org/). The selected tiles can reveal your route. The separate **인터넷 상세 지도** setting loads nearby detail while playback is paused.

## Look back on a year of travel

Open the atlas, select a year and open the annual highlights. The film starts a chapter when the trip or month changes. Arrange the first four photos for a poster, preview the crop and save a 1440 × 1800 PNG.

The retrospective uses local photo classifications and trip statistics. Edit a photo-based draft or a monthly account, check the categories and save your text. This feature does not send photographs to an external AI service.

## Backups and recovery

<table>
<tr><th width="33%">Photo storage</th><th width="33%">Backup and recovery</th><th width="33%">New trip</th></tr>
<tr><td valign="top"><img src="docs/screenshots/24.0.1/storage.png" width="300" alt="Photo storage" /></td><td valign="top"><img src="docs/screenshots/24.0.1/backup.png" width="300" alt="Backup and recovery" /></td><td valign="top"><img src="docs/screenshots/24.0.1/new-trip.png" width="300" alt="New trip" /></td></tr>
</table>

1. In the library, open **백업 → 자동 백업 설정 → 폴더 선택하고 켜기**. Choose a folder you control. The app keeps its backups in **MyTravelDiary-3D**, separate from the other edition.
2. Android schedules a daily check while charging and when storage is available. It may run later. The app skips unchanged trips and trips in Trash. To request a backup yourself, tap **지금 백업 요청**.
3. Select **자동 백업 목록과 복원 보기**, choose a copy and confirm. The app checks the files and restores a new trip. The existing trip stays intact. Turning off automatic backups keeps the files.

**Backups are unencrypted.** They can include original photos and locations. A cloud folder may upload them. A copy kept only on your phone will be lost with it.

Use **복원** to open a ZIP or JSON file. For a split backup, keep the index and all parts together and choose **폴더 복원**. To recover a trip still in Trash, choose **휴지통 → 되살리기**.

## Install or update

**Install the 3D APK over your existing 3D installation.** First save a ZIP backup with media outside the app. JSON does not include the original photo and video files. If you use the original legacy app, follow the [migration guide](docs/SIDE_BY_SIDE_MIGRATION.md).

With **앱 실행 시 업데이트 확인** enabled, the app checks for updates when you open it online. If no prompt appears, choose **업데이트 확인** at the top of the library. Scroll down in the prompt if the release notes fill the screen. Tap **업데이트 다운로드** to download, then **설치** and approve the installation in Android.

Tap the app name in the library to check the version. **이 기기의 성능 기록** shows timings and outcomes for the current session. These records stay in memory on the device. Use **기록 지우기** to clear them.

## Creator & project

**Hyeokjae Kwon, M.D., Ph.D.**

[Website](https://hyeokjaekwon26.github.io/) · [GitHub](https://github.com/HyeokjaeKwon26)

The project began with [My Travel Diary](https://github.com/HyeokjaeKwon26/My-Travel-Diary) and continues with **My Travel Diary 3D**, bringing terrain and animated characters to your travel memories. The 3D edition is a separate app and can be installed alongside the original 2D version.

## Disclaimer · Before you use the app

- **This app is for reliving trips.** Maps, elevations, place names, and detected travel modes can be inaccurate. Gap connections and character movements include estimates and artistic effects. Do not use them for navigation or as proof of an exact location.
- **Keep your originals and backups.** Saved selections and JSON backups do not include media files. Optional app-owned copies are removed when the trip is permanently deleted from Trash or the app is uninstalled. Keep a photo-inclusive ZIP backup outside the app.
- **Review videos before sharing.** The full route, place names and signs in photos can still reveal a location. Map and terrain requests can use network data.
- **Playback and export performance vary by device.** Warranty and liability terms are in sections 15–17 of the [AGPL-3.0 license](LICENSE).

**[Full Disclaimer · English / 한국어](DISCLAIMER.md#english)** · **[Privacy and data handling](docs/PRIVACY_3D.md)**

---

### More to explore

**[Installation & user guide](docs/INSTALLATION_3D.en.md)** · **[Downloads & release news](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases)** · **[Feedback & issues](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)**

Map data by © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), Natural Earth, [GSHHG](https://www.soest.hawaii.edu/pwessel/gshhg/), [OpenFreeMap](https://openfreemap.org/) and [GeoNames](https://www.geonames.org/export/). [terrain](docs/TERRAIN_PACKS.md) · [music](docs/MUSIC_LICENSES.md) · [AGPL-3.0](LICENSE).

For build instructions and technical details, see the **[developer guide](docs/DEVELOPMENT.md)**.

Scenery uses [MODIS land cover, climate normals from Beck et al. and NOAA elevation data](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps#data-credits-and-limitations). See [data processing and licensing](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/blob/main/LANDCOVER.md).

Optional landmark recognition uses regional [Google Landmarks v1](https://www.kaggle.com/models/google/landmarks/tfLite) models. [Place data and model credits](app/src/main/assets/place_sources.txt)
