# My Travel Diary 3D user guide

[Download 22.0.0 for Android 8.0 or later](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v22.0.0/My-Travel-Diary-3D-22.0.0-universal.apk) · [Screenshots](../README.en.md) · [한국어](INSTALLATION_3D.md)

## What changed in 22.0.0

**Open a saved trip and press play.** No need to import the trip again or reanalyse your photos.

- **Place names**　At high playback speeds, the header shows the region while towns and roads stay on the map. Pause for details about the current location.
- **Continuous travel**　When two legs of the same journey connect and use the same mode of transport, the trip can pass through an automatic stop without pausing if there are no photos to show. The stop stays in the chapter list. Selected photos and manually marked visits keep their own scenes.
- **Route corrections**　An imported drive can start or end at a coordinate copied from another time. The player only corrects it when several GPS fixes agree with the adjacent visit. Original coordinates and recorded distances stay intact.

New videos follow the same route and stop rules. Export again to apply the changes to a previously saved video.

The word ‘인근’ means nearby. If the app shows a distance next to a town, it is the approximate straight-line distance to its centre. The label does not add a visit to your diary.

## Starting a trip

Tap **새 여행** to start from photos, import a timeline or restore a backup. The screenshots use test journeys. You can still open sample trips saved in older versions.

## Map labels during playback

The map leaves room for the info button and map credits as the playback controls move. Tap **ⓘ** to check the map sources. Close the panel to return to the same point in the trip. Your saved route and exported videos stay the same.

Keep the existing 3D app installed. Open it online with startup checks enabled, or tap **업데이트 확인** in the library to check manually.

## Review a saved route

- **Review a saved route.** In the diary, choose **경로·사진 관리 → 타임라인 다시 분석** and open the original Timeline JSON. Compare distances and travel modes before you tap **경로 적용**. Use **분석 전 경로로 되돌리기** in the same menu to restore the previous route.
- **Follow connected roads and paths.** For nearby fixes, the app looks for a connected road, rail line, footpath or ferry route on the saved map. It checks direction and bridge or tunnel levels. When several routes fit equally well it keeps the recorded line. A sudden jump and immediate return are checked against travel speed and location uncertainty.
- **Save detail for later stops too.** In map settings, open **오프라인 지도 → 여행 경로 상세 지도**. Enable **Wi-Fi에서 정밀 지도 자동 저장** to see **긴 여행 지도 이어받기**. This separate switch allows up to six consecutive passes on unmetered Wi-Fi.

Review leaves your notes, visits and photos in place. It skips manual edits, mismatched intervals and splits that could break photo links. Map-based adjustments affect replay and export only. Sparse GPS records may still differ from the path you took.

## Choose photos again

Open **경로·사진 관리** in a diary to see how many photos can reuse earlier results and how many need a landmark check.

- **Changed your preferences?** Choose **사진만 다시 고르기**. If the saved analysis is complete, the app picks photos for playback and each movie length without opening the originals.
- **Added a regional model?** Choose **명소만 추가 확인** when offered. It keeps the face and scene results. The app flags names inferred from the scene and the camera location.
- **Making a movie?** Check the estimated file size and access to the original files before you start. Save your usual settings with **내 스타일 저장**.

Search the library by file name or diary text. In Backups, **미백업 · 변경 · 미검증 여행만 선택** selects trips with missing, outdated or unverified backups.

## Update without losing a trip

Install the 3D APK over your existing 3D app. The two editions have independent libraries. If you are moving from an earlier legacy package, read the [migration guide](SIDE_BY_SIDE_MIGRATION.md) first.

1. Save a backup that includes your photographs outside the app. Original files linked from the gallery must remain accessible.
2. Open the app online. If the startup check is off or the prompt does not appear, use **업데이트 확인** at the top of the library.
3. Tap **업데이트 다운로드**. Once the file and signature have been verified, tap **설치** and confirm in Android.
4. Open an existing trip. Reanalysis is optional. If installation fails, check the edition, available space and Android installer permissions before trying again. Keep the installed app and its data.

## Pick photos in the background

The initial pass uses the models installed on your phone. Open the map and diary as soon as the trip is saved. To resume a stopped analysis, choose **작업 → 완료된 항목 유지하고 다시 시작**. For an interrupted library scan, choose **이어하기**.

## Save a map before a trip

1. Open a saved trip. Go to map settings and select **오프라인 지도**. The movie setup screen offers the same option.
2. Check the region count and download size, then tap **지도 받기**. The phone calculates which regions cover the route. Several trips can share one region.
3. Version 17.0.0 includes shorelines and lakes. Regional downloads add river detail to the map, themes and video.
4. **저장한 구역 관리** removes the selected regions for all trips that share them. Trips and photos stay in place. The built-in map covers missing regions.

Automatic preparation is optional. When enabled, opening a trip on unmetered Wi-Fi downloads the missing regions. If a transfer stops, completed regions remain available. Tap **지도 받기** again to resume.

In **여행 경로 상세 지도**, turn on **Wi-Fi에서 정밀 지도 자동 저장** to prepare maps over unmetered Wi-Fi when a diary is open and playback is stopped. This is off by default. You can also save a single trip manually.

Tap **경로 상세 지도 저장 → 동의하고 상세 지도 받기** to save streets, buildings and names around stops and along selected parts of the journey. OpenFreeMap receives your IP address and tile coordinates, which may reveal the route. The app plans for up to 1,024 tiles per journey. It processes up to 192 tiles and 24 MiB per pass, keeps up to 128 MiB of maps across trips and caches up to 24 MiB of rendered images. Completed tiles remain after cancellation. Removing data through **상세 지도 관리** affects other trips using those tiles. **인터넷 상세 지도** separately caches the visible area while paused.

## Start with your photos or Timeline

Choose **여행 만들기** or **새 여행**.

- Under **사진**, tap **사진만 불러오기** to expand the time zone and date options, then **사진 선택 후 만들기** to pick photos. The app makes a local copy of each image. The app groups them by capture date and connects known GPS points with estimated paths. An explicit capture offset takes precedence. If it is missing, you can use the time zone of the photo location. Set a fallback date only for undated images.
- **타임라인** imports a Timeline JSON file for the dates you pick. Gallery matching is limited to the media you authorize. Grant access to photo locations for more precise placement.
- **백업 복원** imports a travel archive. Use **백업 → 폴더 복원** for a split archive.

<a id="timeline-export"></a>

### A. Save your location history as JSON

First, check the trip dates under **Google Maps → profile picture → Your Timeline**. Export from the phone that holds those records.

1. Open your phone's **Settings** app.
2. Select **Location → Location services → Timeline**.
3. Choose **Export Timeline data**, then **Continue**.
4. Pick a folder you will recognize, such as **Downloads**, and save.
5. Wait for export to finish. The **`.json` file** is what you will select in the app; do not edit it or split it by travel date.

These steps follow [Google's Android Timeline export guide](https://support.google.com/maps/answer/6258979?co=GENIE.Platform%3DAndroid&hl=en). If your menus differ, consult that guide or search for `Timeline` in your phone settings.

**If you get stuck**

- **No export option:** Update Google Maps and check that this device holds the history. Timeline is unavailable on Android Go.
- **No records for the trip dates:** Check the account and phone used during the trip. This app cannot recover unrecorded or deleted routes from photos alone. You can still make a diary by choosing **사진 → 사진만 불러오기**.
- **Backup is on, but there is no file:** Enabling Timeline backup does not create the JSON file you need to select. Use **Export Timeline data** above.
- **Can I use Google Takeout on a computer?** For your first trip, use the phone export steps above. Import needs a JSON file containing actual journey records, not a ZIP archive or a screenshot of the map.

## Review the photos in a trip

Tap the title to change it or select a suggested title and subtitle. Use the photo book to edit notes. Open **경로·사진 관리** in the diary to choose a mode. The **작업** menu in the library offers standard reanalysis and full reconstruction.

| Choose | Use it to |
| --- | --- |
| 사진만 다시 고르기 | Ranks photos from saved results without opening originals or downloading models. |
| 명소만 추가 확인 | Checks eligible photos for landmarks and reuses face and scene results. |
| 모델을 받지 않고 분석 | Checks photos using only installed models. |
| 일반 재분석 | Reuse valid results and analyze new or edited photos. The app can download regional models. |
| 정밀 분석 | Enable the switch before starting to check faces and landmarks even in photos that received a quick scan. |
| 전체 재구성 | Search authorized gallery photos from the same trip dates, review proposed placements and apply only selected changes. |

Manual cover choices and journal edits are retained. The latest analysis can be undone while its resulting state is intact. A later analysis may replace the previous undo record.

## Make a film or a protected photo edition

The map play button opens journey playback. The video action beside the trip title opens export. Choose the themes independently. The 3D edition offers a fixed-bearing overhead camera for winding roads. The exported film uses elevation data already on your device.

The map check samples up to five points on each segment. Explore important places online first. The encoder uses the stored maps. **장면 편집** lets you adjust pictures and duration. Musical timing shifts still-photo cuts by up to 0.18 seconds while respecting video clips and manual durations. Find completed videos under **작업 → 완성 영상과 저장 공간**. Confirm that a gallery copy exists before deleting an app copy.

Open **장면 편집 → 여행 검토** to preview suggested timing. Enable **사진책에도 반영** if you also want to update automatically arranged photo book pages.

Version 17.0.0 uses one video for preview, saving and sharing. Check the route, labels, photos and addresses before sharing. To export selected photos as a PDF or PNG without location labels, open **위치 없는 화보 · PDF/PNG** in the diary. This does not change the video.

For an existing trip, map and playback changes apply when you reopen it. To recover additional GPS observations, import the original Timeline JSON for the same dates as a separate trip. Keep your old trip and edits until you have compared both versions. Export again to make a new MP4.

## Look back on a year

In the world atlas, choose a year and open the annual highlights. Long-press a picture to inspect it and rearrange the selected shots. The film starts a new chapter when the month or trip changes. Save a photo book PDF or preview a 1440×1800 poster using up to the first four pictures. The retrospective combines local photo labels and trip statistics. Check the draft, make edits and save the text before closing the editor.

## Back up and restore

A JSON file contains travel records and references. Keep the original media separately. A media ZIP bundles the originals. For large trips, choose a dedicated folder for split backups of up to 32 GiB per trip. The app divides large files into 32 MiB pieces and verifies existing pieces before reuse. Keep the entire directory together. Two backups may share a piece. Restoring a folder creates a separate trip.

The verification date refers to the time the archive was saved. Later changes outside the app may only be detected during restore. The files are unencrypted and may contain locations and photographs.

[Report a problem](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues) · [Privacy](PRIVACY_3D.md) · [Project](../README.en.md)
