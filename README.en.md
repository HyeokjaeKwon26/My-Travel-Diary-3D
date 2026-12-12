# My Travel Diary 3D

[한국어](README.md) · **English** · Android 8.0+ · **3D 3.5.0**

Follow your Google Maps Timeline across 3D terrain and see the photos you took along the way. Save the journey as an MP4 or collect each day’s photos in a photo book.

**[Download APK](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v3.5.0/My-Travel-Diary-3D-3.5.0.apk)** · [3.5.0 release notes](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/tag/v3.5.0) · [Installation guide](docs/INSTALLATION_3D.en.md) · [Report an issue](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)

<img src="docs/screenshots/3.5.0/realm.png" width="960" alt="A car between spring woodland and two forts in Gangwon with the Realm theme" />

*A 26.8 km illustrative route in Gangwon, captured in the 3D app during playback.*

## Reading the map in 3.5.0

On the route above, the top panel shows **대한민국** (South Korea) and **강원도** (Gangwon). Dark signs mark the stops in the diary. Triangles mark peaks and dots mark nearby towns. A place name on the map does not mean you stopped there.

All five illustrated themes show the region at the top center in landscape and at the top left in portrait. In exported MP4s, look below the route for the country and region.

| Portrait playback | Landscape MP4 |
| :---: | :---: |
| <img src="docs/screenshots/3.5.0/portrait.png" width="180" alt="Gangwon and distance traveled at the top left of a portrait screen" /> | <img src="docs/screenshots/3.5.0/region.png" width="640" alt="South Korea and Gangwon below the route in the exported video" /> |

The app includes about 240,000 place names from [GeoNames](https://www.geonames.org/export/), administrative regions from [Natural Earth](https://www.naturalearthdata.com/) and shaded relief derived from [NOAA elevation data](https://www.ncei.noaa.gov/products/etopo-global-relief-model). These layers work offline. [Map data and processing](docs/BASEMAP_SOURCE.md)

**인근** means a city is nearby. Region labels are approximate near borders and may be absent over water or where the route is missing.

## See a photo full screen

Tap a photo during playback to pause and see it full screen. Tap again to return to the same point, then press play to continue. The entire photo fits inside the frame, including in portrait and landscape MP4s.

<img src="docs/screenshots/3.5.0/photo.png" width="720" alt="A mountain photo shown at its original aspect ratio during playback in Gangwon" />

*The demonstration pairs a [sample photograph](https://images.unsplash.com/photo-1464822759023-fed622ff2c3b) with an illustrative route in Gangwon. The photograph was chosen to show framing and does not identify the location.*

## Choose a map for playback and export

In **문명 대륙** (Realm), flags mark your stops. The gold line traces the road behind you and dots show the way ahead. The hexagons decorate the terrain. Your route still follows the recorded coordinates.

Trees and buildings are anchored to the ground and face the camera. They stay upright as the camera tilts.

1. Tap the palette during playback, or open **지도 설정 → 여정 지도 테마 → 변경** in the diary.
2. In the video editor, tap **영상 지도 테마 → 변경**. You can keep the original map for playback and use Realm for the exported film.

| Realm · Tokyo | Ink landscape · Gangwon in autumn |
| :---: | :---: |
| <img src="docs/screenshots/3.5.0/capital.png" width="440" alt="Realm · Tokyo" /> | <img src="docs/screenshots/3.5.0/forest.png" width="440" alt="Ink landscape · Gangwon in autumn" /> |

| Ink landscape · Same route in winter | Miniature Adventure · Amazon |
| :---: | :---: |
| <img src="docs/screenshots/3.5.0/winter.png" width="440" alt="Ink landscape · Same route in winter" /> | <img src="docs/screenshots/3.5.0/amazon.png" width="440" alt="Miniature Adventure · Amazon" /> |

| Pixel RPG · Sahara | National Park Atlas · Tokyo |
| :---: | :---: |
| <img src="docs/screenshots/3.5.0/sahara.png" width="440" alt="Pixel RPG · Sahara" /> | <img src="docs/screenshots/3.5.0/city.png" width="440" alt="National Park Atlas · Tokyo" /> |

These 3.5.0 screenshots use the same illustrative route shape in each region on an Android emulator. Trees, forts and buildings represent the scenery. Their positions are illustrative.

## How seasons and scenery work

Choose the original map or one of five themes. Each theme uses land cover, elevation and the local trip date. Seasons reverse in the Southern Hemisphere. Monthly rainfall distinguishes wet and dry seasons in the tropics. Snow and foliage reflect typical conditions, so they can differ from the weather on the day.

| Playback theme picker | Regional download settings |
| :---: | :---: |
| <img src="docs/screenshots/3.5.0/themes.png" width="300" alt="Playback theme picker" /> | <img src="docs/screenshots/3.5.0/environment.png" width="300" alt="Regional download settings" /> |

The app includes a global overview. By default, it downloads regional detail from [GitHub](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps) on unmetered Wi-Fi. Choose **받지 않음** to use bundled and cached data only, or **모든 연결** to allow mobile data. GitHub receives your IP address and the region IDs requested.

## Installation and updates

With **앱 실행 시 업데이트 확인** (Check on launch) enabled, the app checks for a newer release when you open it online. If no prompt appears, tap **업데이트 확인** (Check for updates) at the top of the home screen. You can also find it under **ⓘ**. Tap **업데이트 다운로드** (Download update), then **설치** (Install) and confirm in Android. If you use the original app, read the [migration guide](docs/SIDE_BY_SIDE_MIGRATION.md) first. Keep a ZIP backup with media outside the app.

## App information and updates

Tap **My Travel Diary 3D** or **ⓘ** at the top left of the home screen. You can see the version, build number and developer’s name offline. From there, open the developer’s website or GitHub project, or tap **업데이트 확인** (Check for updates).

| Home screen | App information |
| :---: | :---: |
| <img src="docs/screenshots/3.5.0/home.png" width="300" alt="My Travel Diary 3D home screen with the info icon next to the app name" /> | <img src="docs/screenshots/3.5.0/about.png" width="300" alt="My Travel Diary 3D version 3.5.0, build 20, developer and update button" /> |

If you use **My Travel Diary 3D New** or **My Travel Diary 3D**, install the 3D APK over your existing app to keep your trips and saved media.

## Try a trip before importing anything

Try **Generate Sample Demo Trip (Boston & Niagara)** for the photo book shown below, or follow these steps to explore the Grand Canyon. Both demos work without personal location history or photos.

1. Install the app and tap **+ New Travel Story**.
2. Choose **Try Grand Canyon 3D • illustrative route**.
3. Tap **여정 재생** (Play journey) on the map. Use the fullscreen button on the playback controls for a bigger view.

## Create a trip → relive it → keep it as a video

### 1. Choose your travel history and dates

Have a **JSON file exported from Google Maps Timeline** and your **trip photos on your phone** ready. JSON is simply the file containing your location history. You can import it directly.

**Export the JSON file on Galaxy and other Android devices**

1. On the phone holding your travel history, open **Settings**.
2. Go to **Location → Location services → Timeline**.
3. Choose **Export Timeline data → Continue**.
4. Save to an easy-to-find folder such as **Downloads**, and wait for export to finish.
5. In My Travel Diary 3D, choose **+ New Travel Story → Choose Timeline JSON File** and select the **`.json` file** you just saved.

Menu names can vary by device. For missing menus or empty history, see [preparation and troubleshooting](docs/INSTALLATION_3D.en.md#timeline-export). The export steps follow [Google's official instructions](https://support.google.com/maps/answer/6258979?co=GENIE.Platform%3DAndroid&hl=en).

**No need to zip or upload your photos.** Keep the original trip photos on your phone, then tap **Enable** on the new-trip screen to allow photo access. If you allow only selected photos, only those can be included. Download any photos stored only in Google Photos or another cloud service to your device first.

Choose **+ New Travel Story → Choose Timeline JSON File**, optionally name the trip, and select the first and last days on the calendar. Allow access to the photos you want to use, then tap **Reconstruct Travel Story**. Progress and estimated time remaining appear during preparation.

### 2. Follow your memories along the route

Open a trip and tap **여정 재생**. In landscape, look to the left for travel mode and distance and to the right for the date and trip day. Vertical ticks mark days and small dots mark photos. Drag the timeline to revisit a moment, change the playback speed or mute the music.

The vehicle pauses where each selected photo appears along the route. If GPS is missing or conflicts with the route, the app estimates the position using the trip log and capture time.

### 3. Export your video

Tap the **clapperboard** at the top right of the diary to open **여행 영상 만들기** (Create travel video). Switch between portrait and landscape to see how the title and subtitle fit the opening frame.

1. Choose orientation, resolution and frame rate under **화면과 화질**. Check the values in the preview.
2. Compare the duration and photo counts for stops and travel in **하이라이트** (Highlights), **기본** (Standard) and **긴 이야기** (Extended).
3. Check **배경 음악** (Music) and **집 주소 간략히 표시** (Shorten home address). The latter changes place labels. Routes and photo contents remain visible.
4. Tap **영상 만들기** (Create video). When the video is ready, choose **영상 재생** (Play), **사진첩에 저장** (Save to gallery) or **공유하기** (Share).

**[Full guide · installation, photos, map settings, and backups →](docs/INSTALLATION_3D.en.md)**

## Photos along the route

Open **Boston & Niagara** and tap **AI 사진 큐레이션** (AI photo curation) below the map. The standard cut shows a flight photo between Boston and Niagara Falls. The app used the capture time to place it halfway along the flight.

| Travel diary | Why each photo was chosen | Video settings |
| :---: | :---: | :---: |
| <img src="docs/screenshots/3.5.0/diary.png" width="280" alt="3D map with the AI photo curation card below it" /> | <img src="docs/screenshots/3.5.0/curation.png" width="280" alt="Two stops and a flight photo halfway along the route" /> | <img src="docs/screenshots/3.5.0/export-wide.png" width="280" alt="Landscape highlights at 720p and 60 fps" /> |

- **Where do the photos come from?** The app initially reserves about 40% of the available slots for photos taken in transit. It favors different points along a long route and gives unused slots to photos from stops.
- **Why this photo?** Google ML Kit analyzes scenes and faces on your phone. The app also considers sharpness, composition, expressions and proximity to landmarks. It favors a different scene when several photos look alike.
- **Can I choose my own?** Open a photo and tap **Use as Representative Photo**. The app prioritizes your picks and gives similar subjects a small boost within this trip. **사진 다시 고르기** (Choose photos again) keeps your manual choices.

Opening a trip can take longer while the app first analyzes its photos.

## Choose a title and subtitle

Name the trip **Boston to Niagara Falls** to highlight the route, or **Summer in Niagara Falls** to remember the season. The app suggests titles and subtitles offline. Choosing English changes the suggestions and subtitle. The controls remain in Korean.

| English title suggestions | Photo book |
| :---: | :---: |
| <img src="docs/screenshots/3.5.0/title-en.png" width="300" alt="Summer in Niagara Falls and its suggested subtitle" /> | <img src="docs/screenshots/3.5.0/book-page.png" width="300" alt="The first page of the Boston Back Bay chapter" /> |

1. Leave the title suggestion checkbox on when importing a trip. For a saved trip, tap its title or **여행 제목 추천 · 부제 편집** below the map.
2. Choose **한국어** or **English**. Tap **다른 추천 보기** to cycle through three sets of six suggestions per language. When a region is unknown, the app can use the dates and duration.
3. Type your own subtitle, hide it with **부제 숨기기**, or return to **자동 생성** for an automatic subtitle.
4. Tap **저장** to update the trip list, photo book and the opening and closing scenes of future exports. A custom photo book cover title stays in place.

## Music for journeys and exhibitions

Close journey playback with **X** and start again to hear the soundtrack from the beginning. Pause and resume to continue where you left off. If you muted the music, it stays muted when you restart playback in the same diary.

Open **여행 사진책 → 사진전 상영 → 사진전 열기** (Photo book → Exhibition → Open), then tap **자동 상영** (Play). **창가의 여행** (The Window Seat, 2:23) starts with the slideshow and keeps playing across photos. The same track plays in exhibitions combining several trips.

The app keeps the screen on during autoplay, even when muted. Your usual screen timeout applies when you pause, open the overview, finish the show or leave the app. Saved HTML exhibitions can keep the screen on only if the browser allows it.

We created The Window Seat with Gemini using a [text prompt](docs/GEMINI_WINDOW_SEAT.txt). It plays offline. Your photos and travel records stay on your device.

| Exhibition settings | Slideshow in progress |
| :---: | :---: |
| <img src="docs/screenshots/3.5.0/gallery-options.png" width="300" alt="Exhibition settings for text, places and dates" /> | <img src="docs/screenshots/3.5.0/gallery-playing.png" width="300" alt="A running slideshow with the music note and pause controls" /> |

Saved and shared HTML files always include the music for offline playback. Use the **music note** to mute or unmute the current show. Muting does not change the saved file.

## Smoother travel videos

Watch the camera follow a sharp turn or pull back as a flight takes off. It looks ahead along the route to smooth changes in direction and zoom. As you cross into a new area, the old and new maps line up on the terrain and fade from one to the other. Before encoding a video, the app plans the camera position and zoom for every frame.

Tap the **clapperboard** at the top right of the diary. Under **화면과 화질** (Orientation and quality), choose a layout and resolution. Select **60 fps · 부드럽게** for fast movement. The opening preview shows the output dimensions and frame rate.

| 1080p · 30 fps | 720p · 60 fps |
| :---: | :---: |
| <img src="docs/screenshots/3.5.0/export.png" width="300" alt="Portrait opening preview at 1080p and 30 fps" /> | <img src="docs/screenshots/3.5.0/export-60.png" width="300" alt="Landscape preview at 720p with 60 fps selected" /> |

**No 60 fps option?** It appears only when the device can encode that frame rate at the selected size and orientation. Try 720p if it is unavailable at 1080p. Choose 30 fps for a smaller file and a faster export.

## Preview the exported film

<img src="docs/screenshots/3.5.0/replay.gif" width="672" alt="Excerpt from a Realm film exported in Gangwon" />

*This four-second GIF shows a photo giving way to the route in a landscape 720p MP4.*

| Opening | Trip photo | Closing |
| :---: | :---: | :---: |
| <img src="docs/screenshots/3.5.0/opening.png" width="290" alt="Opening" /> | <img src="docs/screenshots/3.5.0/route.png" width="290" alt="The travel photo with a Gangwon caption" /> | <img src="docs/screenshots/3.5.0/closing.png" width="290" alt="Closing" /> |

## Common questions

**Can I delete the original photos and still see them in my trip?**

Use **사진 보관·백업 → 사진·동영상 모두 앱에 보관** to keep local copies. Successfully copied media remain available without gallery originals. Uncopied media still need the originals and permission. Permanently deleting the trip from Trash or uninstalling the app deletes its copies. Export a photo-inclusive backup before changing phones. Saved MP4s remain independent. Older releases of the original app do not include this storage feature.

**Do I need an internet connection?**

You can replay and export trips offline with the bundled map and saved data. Downloading new detail and checking for app updates require internet access. Street and scenery downloads have separate controls. Elevation downloads also have their own settings.

**Does it work on phones and tablets?**

The layout adapts to Android phones and tablets. Both live journeys and saved videos support fullscreen and landscape viewing. Playback performance and export time vary by device. There is no iPhone app.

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
- **Playback and export performance vary by device.** Warranty and liability terms are in sections 15–17 of the [AGPL-3.0 license](LICENSE).

**[Full Disclaimer — English / 한국어](DISCLAIMER.md#english)** · **[Privacy and data handling](docs/PRIVACY_3D.md)**

---

### More to explore

**[Installation & user guide](docs/INSTALLATION_3D.en.md)** · **[Downloads & release news](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases)** · **[Feedback & issues](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)**

Map data by © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), Natural Earth and [GeoNames](https://www.geonames.org/export/). [terrain](docs/TERRAIN_PACKS.md) · [music](docs/MUSIC_LICENSES.md) · [AGPL-3.0](LICENSE).

For build instructions and technical details, see the **[developer guide](docs/DEVELOPMENT.md)**.

Scenery uses [MODIS land cover, climate normals from Beck et al. and NOAA elevation data](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps#data-credits-and-limitations). See [data processing and licensing](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/blob/main/LANDCOVER.md).
