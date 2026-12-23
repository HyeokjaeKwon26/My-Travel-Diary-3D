# My Travel Diary 3D

[한국어](README.md) · **English** · Android 8.0+ · **13.0.0**

Build a travel diary from your phone's photos or Google Maps Timeline. Replay a route on 3D terrain, then gather photos from several trips into a PDF or a short film with music.

**[Universal APK](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v13.0.0/My-Travel-Diary-3D-13.0.0-universal.apk)** · [ARM64 APK](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v13.0.0/My-Travel-Diary-3D-13.0.0-arm64-v8a.apk) · [Release notes](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/tag/v13.0.0) · [User guide](docs/INSTALLATION_3D.en.md) · [Report an issue](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)

Choose the universal APK if you are unsure which version fits your device. To update, keep your current 3D app installed and approve the update in Android.

<img src="docs/screenshots/13.0.0/playback.png" width="950" alt="Grand Canyon · 3D 13.0.0" />

*Grand Canyon sample playing in 3D 13.0.0 on Android 16.* [Map sources and resolution](docs/earth-surface.md)

## What changed in 13.0.0

- **Edit a journey.** In **여정 다듬기**, hide a stop or merge it with the previous stop on the same day. Preview the change before applying it. You can restore the original route at any time. Photos stay in the diary.
- **Get ready for a trip offline.** Open **오프라인 준비** to check what is already on your phone. Choose **한 번에 준비** to save available media and regional data. Detailed street maps require a separate download.
- **Add a route to a photo book or exhibition.** Enable place names and the map. The summary connects rounded locations in visit order and excludes detected private places. Check photos and captions yourself before sharing.

<table>
<tr><th width="33%">Merge two stops</th><th width="33%">Check offline files</th><th width="33%">PDF route summary</th></tr>
<tr><td valign="top"><img src="docs/validation/13.0.0/editor.png" width="300" alt="Merge two stops" /></td><td valign="top"><img src="docs/validation/13.0.0/offline.png" width="300" alt="Check offline files" /></td><td valign="top"><img src="docs/validation/13.0.0/route.png" width="300" alt="PDF route summary" /></td></tr>
</table>

The app information dialog now opens correctly with the folded map icon.

### Replay compared with 12.0.1

| First frame | Median frame | 95th percentile |
| --- | --- | --- |
| 643.58 → 573.04 ms | 7.78 → 4.86 ms | 33.83 → 11.18 ms |

Six runs per version on the same Android 16 emulator, 648 frames each at 1×, 4× and 8× combined. The first column is the median of the six starts. Frame times include pixel readback. Phone performance varies. [Methods and results](docs/validation/13.0.0/README.md) · [Measurements](docs/validation/13.0.0/metrics.json)

In four additional runs under variable host load, the median was 15.87 → 8.56 ms and P95 was 83.31 → 42.38 ms. [Separate results](docs/validation/13.0.0/frames/confirm3-2-B.csv)

<table>
<tr><th width="33%">Trip library</th><th width="33%">Create a trip</th><th width="33%">Travel diary</th></tr>
<tr><td valign="top"><img src="docs/screenshots/13.0.0/home.png" width="300" alt="Trip library" /></td><td valign="top"><img src="docs/screenshots/13.0.0/import.png" width="300" alt="Create a trip" /></td><td valign="top"><img src="docs/screenshots/13.0.0/diary.png" width="300" alt="Travel diary" /></td></tr>
</table>

## Choosing photos again

Open **사진 다시 고르기** in a diary to see how many photos can reuse earlier results and how many need a landmark check.

- **Changed your preferences?** Choose **사진만 다시 고르기**. If the saved analysis is complete, the app picks photos for playback and each movie length without opening the originals.
- **Added a regional model?** Choose **명소만 추가 확인** when offered. It keeps the face and scene results. The app flags names inferred from the scene and the camera location.
- **Making a movie?** Check the estimated file size and access to the original files before you start. Save your usual settings with **내 스타일 저장**.

Search the library by file name or diary text. In Backups, **미백업 · 변경 · 미검증 여행만 선택** selects trips with missing, outdated or unverified backups.

## Open your trip while the app picks photos

Import photos or a Timeline file. Once the diary is saved, you can follow the route and read the entries while the app chooses photos for playback and each film length. The first pass uses landmark models already on your phone.

To take another look at faces and landmarks, open **작업 → 여행별 일반 재분석 · 전체 재구성**, choose a trip and turn on **정밀 분석**. This checks photos that received a quick scan. You can keep your existing trips and manual cover choices.

When a burst contains the same image at the same location, the app can reuse the analysis. A changed expression or composition gets a separate check. If an analysis stops, reopen **작업** and choose **완료된 항목 유지하고 다시 시작**. For a library-wide analysis, use **이어하기** in the library.

[10.0.0 and 9.0.0 test results](docs/VERIFICATION_10_0.md#english)

## Start with photographs

Choose photos or a Timeline file when starting a trip. Photo imports group images by capture date and connect known GPS locations into an estimated path. You can use the local time zone at the capture location when the photo lacks an offset. Two sample trips are available at the bottom of the import screen.

<img src="docs/screenshots/13.0.0/names.png" width="300" alt="Title suggestions" />

## Find photos missing from an existing trip

Open **사진 다시 고르기** in the diary to review the available options. **작업** in the library also offers standard reanalysis and full reconstruction.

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

In 3D the playback surface keeps its size as terrain rendering resolution changes. In movie setup, **지도 준비 상태** checks cached street detail at up to five points per segment.

<img src="docs/screenshots/13.0.0/movie.png" width="300" alt="Video settings" />

In **장면 편집 → 여행 검토**, tap a gold marker to inspect a scene. Preview the suggested timing before you save. The app keeps durations you set yourself. The optional **사진책에도 반영** setting updates automatically arranged pages, up to three photos per day.

Photo cuts can follow musical accents in the built-in score. The adjustment is limited to 0.18 seconds. Video clips and durations you set yourself stay unchanged.

Open **보호 구역 설정 · 위치 없는 사진 상영본** to review which photos to share. The protected photo editor excludes images around the start, end, home, work and stops you choose. Set the radius to 500 m, 1 km or 2 km. Videos and photos without confirmed GPS stay out. The protected edition omits maps and place names. Check visible faces and signs yourself.

## Save place names and streets for offline replay

Open an existing trip to see regional and local names on the default map. You can keep your current photo selection.

1. Open **오프라인 지도** in map settings or movie setup.
2. Tap **지도 받기** to save [coastlines, lakes and rivers](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/tag/charts-v1.0.0). **준비 완료** refers to these regional files.
3. For streets and buildings, tap **경로 상세 지도 저장**, review the notice and select **동의하고 상세 지도 받기**. The app saves additional detail around stops and along selected stretches of the journey.

The default map and five themes use the same saved data for playback and export. The app selects up to 96 tiles per trip. Some sections of long routes may have only the built-in map. Pinned street tiles use up to 128 MiB across trips.

## Look back on a year of travel

Open the atlas, select a year and open the annual highlights. The film starts a chapter when the trip or month changes. Arrange the first four photos for a poster, preview the crop and save a 1440 × 1800 PNG.

The retrospective uses local photo classifications and trip statistics. Edit a photo-based draft or a monthly account, check the categories and save your text. This feature does not send photographs to an external AI service.

## Backups and storage

Review backup status in the library. A dedicated folder can hold a large trip in verified pieces. Repeat backups reuse matching pieces. Keep the entire folder together. These archives are unencrypted and can include photos and locations.

## Install or update

**Install the 3D APK over your existing 3D installation.** First save a ZIP backup with media outside the app. JSON does not include the original photo and video files. If you use the original legacy app, follow the [migration guide](docs/SIDE_BY_SIDE_MIGRATION.md).

With **앱 실행 시 업데이트 확인** enabled, the app checks for updates when you open it online. If no prompt appears, choose **업데이트 확인** at the top of the library. Tap **업데이트 다운로드** to download, then **설치** and approve the installation in Android.

<img src="docs/screenshots/13.0.0/about.png" width="300" alt="Version 13.0.0, build 99" />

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
