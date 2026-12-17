# My Travel Diary 3D

[한국어](README.md) · **English** · Android 8.0+ · **5.0.0**

Build a travel diary from your phone's photos or Google Maps Timeline. Replay a route on 3D terrain, then gather photos from several trips into a PDF or a short film with music.

**[Download the Android APK](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v5.0.0/My-Travel-Diary-3D-5.0.0.apk)** · [What's new in 5.0.0](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/tag/v5.0.0) · [Installation and user guide](docs/INSTALLATION_3D.en.md) · [Report an issue](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)

<img src="docs/screenshots/5.0.0/preview.png" width="768" alt="Map in the Grand Canyon video preview" />

*The Grand Canyon demo in the 5.0.0 3D video preview with the illustrated hex map theme.*

## Review your trip photos in 5.0.0

Open **작업** (Tasks) in the library, tap **여행별 일반 재분석 · 전체 재구성** and choose a trip.

- **일반 재분석** refreshes recommendations for each video length using only photos already in the trip. Your route stays intact.
- **전체 재구성** looks for accessible gallery photos from the trip dates, skips duplicates and proposes placements based on time and location. Compare the results and tap **변경안 적용** to save them.

For all trips, tap **시작** under **전체 여행 재분석**. The library prompt disappears after completion. Open **작업** to review the results or run the analysis again.

| Library after analysis | Task history and rerun | Choose a mode for one trip |
| :---: | :---: | :---: |
| <img src="docs/screenshots/5.0.0/complete.png" width="285" alt="Library after analysis" /> | <img src="docs/screenshots/5.0.0/tasks.png" width="285" alt="Task history and rerun" /> | <img src="docs/screenshots/5.0.0/modes.png" width="285" alt="Choose a mode for one trip" /> |

- **Downloads.** The app uses photo locations and stops to choose regional landmark models. It checks and reuses installed models. Each missing model takes about 23–51 MB and may use mobile data. Your photos stay on your phone.
- **Progress.** You can browse while analysis runs. Check the library or **작업** (Tasks). If you stop or lose your connection, tap **이어하기** (Resume) to skip completed trips.
- **Your edits.** Automatic suggestions may change. Your originals, handpicked photos, diary entries and previously exported videos and PDFs stay intact. [Model selection and troubleshooting in Korean](docs/PLACE_STORIES.md)

## Map detail and motion blur in 5.0.0

- **Route replay.** Open map settings in the diary. Under **여정 지도 테마**, tap **변경** and choose an illustrated theme. If you’re in **오프라인** (Offline) mode, switch to **균형** (Balanced) first. Scroll down and turn on **테마 상세 지도**. This also enables online map detail. OpenFreeMap receives your IP address and the visible map area. The app caches up to 64 MB of roads, waterways and buildings.
- **Video export.** Videos use map data already stored on your phone. In **여행 영상 만들기**, scroll past the video length options and turn on **지도 모션 블러** to smooth fast map movement. Photos and captions stay sharp. Rendering takes longer.

| Grand Canyon replay | Map detail for themes | Motion blur for video |
| :---: | :---: | :---: |
| <img src="docs/screenshots/5.0.0/playback.png" width="285" alt="3D route replay through the Grand Canyon with the illustrated hex map" /> | <img src="docs/screenshots/5.0.0/detail.png" width="285" alt="Map settings with 테마 상세 지도 enabled and the OpenFreeMap data notice" /> | <img src="docs/screenshots/5.0.0/motion.png" width="285" alt="Video settings with 지도 모션 블러 enabled above the music and sharing options" /> |

## Turn a day of photos into a diary entry

Open **장소별 사진 이야기** in your diary to see photos taken at each stop and on the way there. If you recognize a building but can't remember its name, tap **명소 인식**.

| Photos by stop | Landmark models | Diary draft |
| :---: | :---: | :---: |
| <img src="docs/screenshots/5.0.0/places.png" width="285" alt="Photos grouped by date and place" /> | <img src="docs/screenshots/5.0.0/models.png" width="285" alt="Regional landmark models with download sizes" /> | <img src="docs/screenshots/5.0.0/draft-en.png" width="285" alt="English diary draft in the photo book editor" /> |

1. **Analyze one trip.** Tap **받기** beside the region you visited, then **이 여행 다시 분석** to analyze the trip again. Each optional model takes about 23–51 MB. Your phone processes the photos locally. Check the suggested name, especially when you took the photo from a distance.
2. **Write an entry.** Tap **이날 일기 초안 쓰기** on a place card. Choose Korean, English or Japanese for a draft based on your visits and photos. Tap **초안 넣기** to insert it, edit the text and tap **저장** to save it in your photo book. Before saving, **이전 글 복원** brings back your previous text.
3. **Compare visits.** Open **나의 세계 지도 → 다시 찾은 곳** to see the same place on different trips at least 14 days apart. Automatic suggestions exclude photos within 500 m of places marked as home or work.

The app can group a photo without GPS with the surrounding shots when they belong to the same stop and were taken within 10 minutes and 100 m of each other. Your original photo metadata stays intact. [How photos are grouped (Korean)](docs/PLACE_STORIES.md)

## The library and world map

| Trip library | Travel diary | World map |
| :---: | :---: | :---: |
| <img src="docs/screenshots/5.0.0/home.png" width="285" alt="Niagara Falls trip cover with daily photos" /> | <img src="docs/screenshots/5.0.0/journal.png" width="285" alt="The route from Boston to Niagara Falls on 3D terrain" /> | <img src="docs/screenshots/5.0.0/globe.png" width="285" alt="Rotating globe and totals for distance, days and visits" /> |

- **Start from a photo.** Tap a cover or a day in the library. Use **기록 찾기** to search, or filter by year, country or departure month.
- **Start from a place.** Tap a photo on the diary map to open the entry. Pick a date in the diary to focus the map on that day's route.
- **Browse all your trips.** Open **나의 세계 지도** and switch between the map and the globe. Tap a pin and choose **이날의 일기 열기** to jump to that day. Select a year to see distance, days recorded, visits and media totals. Each calendar date counts once.

## Create your first trip

Tap **여행 만들기** on an empty library or **＋ 새 여행** if you already have trips.

| What you have | Where to start |
| --- | --- |
| Photos on your phone | Tap **사진만 불러오기 → 사진 선택 후 만들기**. The app copies the selected files and groups them by capture date. You can supply a date for photos without a timestamp. |
| Google Maps Timeline | Tap **Choose Timeline JSON File**, select the exported JSON, set the dates, allow access to photos and tap **Reconstruct Travel Story**. |
| Just curious | Scroll down to **Try Grand Canyon 3D** or **Generate Sample Demo Trip (Boston & Niagara)**. The library and diary screenshots use the suggested Korean title for the Boston trip. |

For a trip built from photos, the map connects known GPS points with an estimated route. Photos without coordinates still appear in the diary and can go into a film. If you see **Location Metadata Unavailable**, tap **Enable** to allow access to photo locations.

| Photo import | Photo preferences | From pin to diary |
| :---: | :---: | :---: |
| <img src="docs/screenshots/5.0.0/import.png" width="285" alt="Date for photos without a timestamp and the photo selection button" /> | <img src="docs/screenshots/5.0.0/taste.png" width="285" alt="Topics and optional on-device learning from representative photos" /> | <img src="docs/screenshots/5.0.0/pin.png" width="285" alt="Selected day on the world map and the link to its entry" /> |

Open a photo and tap **더 자주** for more like it or **덜 자주** for fewer. Tap again to undo. In **나의 세계 지도 → 사진 취향**, choose scenery, people, architecture and cities, food or activities. You can also let the app learn topics on your device from photos you pick to represent a stop. Reopen the trip to see the new suggestions. Your manual scene edits stay in place.

## Make a film or a year in pictures

| Travel film | Scene editor | Annual highlights |
| :---: | :---: | :---: |
| <img src="docs/screenshots/5.0.0/export.png" width="285" alt="Estimated runtime, scenes at stops and in transit, and map theme" /> | <img src="docs/screenshots/5.0.0/editor.png" width="285" alt="Timeline, live preview and display duration for an individual photo" /> | <img src="docs/screenshots/5.0.0/album.png" width="285" alt="Photo order, PDF and music video options for the selected year" /> |

**For one route**, tap the clapperboard at the top right of the diary.

1. Open **장면 편집** to review stops and photos taken along the way. Replace or remove photos, adjust how long each one stays on screen and tap **완료**.
2. Choose the video map theme, orientation, resolution, length and music. Speed, loop and mute controls affect the preview only.
3. Tap **영상 만들기**. Review the finished film, then tap **사진첩에 저장** to save it to the gallery or share it.

**For several trips**, choose a year on the world map and open **연간 하이라이트**. For all years, use **모든 여행 → 여행 화보집**. The app suggests up to 24 photos across months and trips. Rearrange them, pick the light or dark background and save a PDF or a portrait video with music.

**To leave the route out**, choose **위치 없이 공유 · 사진만 선택** in the film settings. You start with an empty selection. The export includes only the stills you pick and omits maps, place labels, original audio and capture metadata. Photos within 500 m of places marked as home or work in the trip are hidden by default. Check for faces, signs and other details visible in the photos.

## Replay and map settings

| Map settings | Replay themes | About |
| :---: | :---: | :---: |
| <img src="docs/screenshots/5.0.0/settings.png" width="285" alt="Playback settings and regional scenery downloads" /> | <img src="docs/screenshots/5.0.0/themes.png" width="285" alt="Original map and five illustrated themes" /> | <img src="docs/screenshots/5.0.0/about.png" width="285" alt="My Travel Diary 3D version 5.0.0 build 31 and the update button" /> |

- Tap the palette during replay to switch between the original map and five illustrated styles, including ink landscapes, miniature scenery, pixel art, a national park map and a hex map. You can choose a different theme for the exported film.
- Trees and buildings illustrate the region. Snow and fall colors reflect climate averages. Tap **ⓘ** at the lower left to see the map credits.
- The app includes a base scenery map. By default, it downloads regional detail from the [GitHub map repository](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps) on unmetered Wi-Fi. GitHub receives your IP address and the requested region. Choose **받지 않음** to use only bundled and previously downloaded data.
- Start an automatic slideshow from **여행 사진책 → 사진전 상영** to hear [창가의 여행](docs/GEMINI_WINDOW_SEAT.txt). The screen stays awake during playback.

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

Map data by © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), Natural Earth and [GeoNames](https://www.geonames.org/export/). [terrain](docs/TERRAIN_PACKS.md) · [music](docs/MUSIC_LICENSES.md) · [AGPL-3.0](LICENSE).

For build instructions and technical details, see the **[developer guide](docs/DEVELOPMENT.md)**.

Scenery uses [MODIS land cover, climate normals from Beck et al. and NOAA elevation data](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps#data-credits-and-limitations). See [data processing and licensing](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/blob/main/LANDCOVER.md).

Optional landmark recognition uses regional [Google Landmarks v1](https://www.kaggle.com/models/google/landmarks/tfLite) models. [Place data and model credits](app/src/main/assets/place_sources.txt)
