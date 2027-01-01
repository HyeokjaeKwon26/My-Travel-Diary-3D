# Privacy and data handling — 3D edition

> Current source update / 현재 소스 변경: optional app-owned media copies and photo-inclusive ZIP backups are now supported. Statements below about backups without photos refer to the legacy JSON format and previously published APKs. Copies and ZIPs contain original media and metadata; ZIPs are not encrypted. 휴지통에서는 보관본을 유지하며 여행을 영구 삭제하거나 앱을 제거하면 앱 내부 보관본도 삭제됩니다. [Details / 상세 안내](PORTABLE_MEMORIES.md)

Timeline JSON, photo metadata, trip editing, playback and video encoding run on the phone. No account or photo upload service is added by this edition. Photo content is analyzed locally using the bundled ML Kit image labeling and face detection models. The app stores a face count and an aggregate portrait score for each analyzed photo on the device. It does not save facial coordinates or identify people. Google documents SDK collection of device/app information and performance/usage diagnostics; this is distinct from uploading photo contents. See [ML Kit Android data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).

Terrain preparation downloads public elevation tiles from `https://s3.amazonaws.com/elevation-tiles-prod/terrarium/`. That provider receives the requested tile coordinates and your IP address; these can indicate the approximate journey area. Downloads start automatically on unmetered connections when a journey is opened. Mobile-data use requires the terrain dialog option. Pause stops the current journey’s background download. Previously saved terrain remains available without a connection.

Street-level geometry uses the optional OpenFreeMap setting below. The 6.0.0 player no longer requests standard raster tiles.

Photo feature descriptors (visual similarity, quality signals, broad scene labels) are stored in a bounded private cache, keyed by media identity and modification metadata. Deleting this cache triggers local analysis again; it never deletes original photos. Export preparation temporarily freezes up to 96 MiB of existing street tiles, without downloading new areas, and removes that snapshot after encoding.

RC11 also saves each journey's photo selections and analysis in private app data so reopening a journey can reuse them. These saved choices are not copies of the original images: deleting gallery originals makes those photos unavailable to the journey. This local selection snapshot is not included in journey backups; a restored journey prepares its selections again. A video already saved to the gallery retains its encoded photo frames independently of the originals.

Terrain cache is separate from trips and original gallery files. Clearing temporary terrain never deletes either. Pinned regions remain until unpinned and cleared. Terrain source credits and modifications are available offline in the terrain dialog.

Journey backup files contain private location history, place labels, local photo references and any derived photo descriptors present in the opened journey. Store/share them deliberately. They do not include original photos, terrain cache, or operating-system photo permissions. Restoring on the same phone after granting gallery access can reconnect those references; it is not a cross-device photo migration tool. Restoring creates a new journey without replacing an existing one.

17.0.0에서 저장과 공유에 쓰이는 영상은 동일합니다. 집, 직장, 출발지, 도착지가 노출될 수 있습니다. 위치 없는 화보의 보호 설정은 영상에는 적용되지 않습니다.

Version 17.0.0 shares the same movie you save. Start and end locations, home and work, place names and photo contents may be visible. Review the movie before choosing a recipient in the Android sharesheet. Location filtering for PDF and PNG exports does not change the movie.

Android backup is disabled for app data. Exports and backups are written only to the destination you choose. Removing the app removes its private data; keep journey backups and original source files before uninstalling the app.

## 앱 내 업데이트 (New 2.1.0)

앱 실행 또는 백그라운드에서 다시 열 때 기본으로 공식 GitHub의 공개 배포 정보를 확인하며, 업데이트 창에서 자동 확인을 끌 수 있습니다. GitHub에는 HTTP 연결에 필요한 IP 주소 등의 일반 연결 정보가 전달됩니다. 여행 기록·위치·사진·개인 식별자는 요청에 첨부하지 않습니다. APK는 사용자가 다운로드를 누르거나 선택형 Wi-Fi 자동 받기를 켰을 때 받아 앱의 캐시에 보관하며, 설치는 Android 확인 화면에서 승인해야 합니다. [동작과 배포 조건](IN_APP_UPDATES.md)

## 테마용 환경 지도 · Regional scenery

다섯 가지 지도 테마를 사용하면 재생이나 영상 제작을 준비할 때 [GitHub 지도 저장소](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps)에서 파일 목록과 필요한 지역 자료를 받을 수 있습니다. 기본 설정은 데이터 요금이 없는 Wi-Fi입니다. GitHub와 파일 제공 서버는 IP 주소와 요청한 구역 번호를 받습니다. 각 구역은 위도와 경도 각각 10도 범위입니다. 사진, 타임라인 파일, 정확한 GPS 좌표는 이 요청에 포함하지 않습니다.

지도 설정에서 **받지 않음**을 선택하거나 오프라인 모드를 사용하면 저장된 자료만 사용합니다. 환경 자료는 앱 내부에 최대 64 MiB까지 저장합니다. **상세 자료 삭제**는 자동 다운로드를 끄고 이 캐시를 지우며 여행 기록과 사진은 유지합니다.

The five illustrated themes can fetch an index and regional files from GitHub Releases when preparing playback or video export. By default, these requests use unmetered Wi-Fi. GitHub and its file hosts receive the IP address and identifiers for the requested 10° by 10° regions. These requests contain no photos, Timeline files or exact GPS coordinates.

Select **받지 않음** or use offline mode to rely on bundled and cached data. The private scenery cache holds up to 64 MiB. **상세 자료 삭제** clears it and disables automatic scenery downloads. It leaves trips and photos intact.

## 사진 속 명소와 일기 초안 · Landmarks and diary drafts

**명소 인식 → 받기**를 누르거나 **전체 여행 재분석 → 시작** 후 필요한 모델을 자동으로 받을 때 Kaggle과 파일 제공 서버가 IP 주소와 지역별 모델 요청을 받습니다. 사진과 GPS 좌표는 요청에 포함하지 않습니다. 내려받은 모델은 앱 내부에 저장하며 같은 창에서 삭제할 수 있습니다. 명소 인식과 일기 초안 생성은 기기에서 처리합니다. **위키백과에서 지명 검색**을 누르면 브라우저가 해당 지명으로 위키백과에 검색을 요청합니다.

When you download a model manually or start a library scan that downloads missing models, Kaggle and its file hosts receive your IP address and the requested region model. The request contains no photos or GPS coordinates. You can delete downloaded models from the same dialog. Landmark inference and diary drafts run on the device. Choosing the Wikipedia lookup opens a search for that place name in your browser.


## 테마 상세 지도와 사진 재구성 · 5.0.0

**인터넷 상세 지도**는 기본적으로 꺼져 있습니다. 켜면 [OpenFreeMap](https://openfreemap.org/)에 IP 주소와 화면에 보이는 지도 구역의 타일 좌표가 전달됩니다. 앱은 도로·물길·건물 등 지도 자료를 최대 64MiB까지 별도로 저장합니다. 오프라인 재생과 영상 제작에는 저장된 자료만 사용합니다.

**전체 재구성**은 접근을 허용한 갤러리에서 여행 기간에 촬영한 사진을 찾아 기기에서 분석합니다. 변경안을 확인하고 적용해야 여행에 반영됩니다. **일반 재분석**은 이미 등록한 사진만 처리합니다.

The optional detail layer is off by default. When enabled, OpenFreeMap receives your IP address and the tile coordinates of the visible area. The app caches up to 64 MiB of vector data. Offline playback and exports use cached data only. Full reconstruction scans accessible gallery photos from the trip dates on your device and waits for confirmation before applying changes. Standard reanalysis uses only photos already in the trip.

[OpenFreeMap](https://openfreemap.org/) · © [OpenMapTiles](https://openmaptiles.org/) · © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright)

## 5.5.0 · 위치 보호, 회고와 분할 백업

여행 회고는 기기에서 계산한 여행 통계와 사진의 주제 분류를 사용합니다. 회고 작성에 외부 생성형 AI 서비스를 호출하지 않습니다. 회고 파일과 포스터는 직접 선택한 위치에 저장됩니다.

공개 전 위치 보호에서는 선택한 반경 안의 사진과 GPS를 확인할 수 없는 사진을 제외합니다. 사진 자체에 보이는 사람, 주소, 간판은 가리지 않습니다. 직전 재분석과 재구성을 되돌릴 정보는 앱 내부에 저장합니다. 분할 백업은 원본과 여행 기록을 암호화하지 않고 선택한 폴더에 저장합니다. 폴더를 공유하면 위치와 사진이 공개될 수 있습니다.

Travel retrospectives use the trip index and existing on-device photo classifications. No external generative service receives the draft. The protected photo editor excludes photos in the chosen areas and those without confirmed GPS. Faces and text in photographs remain visible. The app retains a local revision for undo. Folder backups include unencrypted originals and travel records. Keep the entire folder private.

## 6.0.0 · 오프라인 지도와 인터넷 상세 지도

**지도 받기**를 누르거나 자동 준비를 켜면 [GitHub Releases](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/tag/charts-v1.0.0)에 접속합니다. GitHub와 파일 전송 서버는 IP 주소와 요청한 구역 번호를 받습니다. 어느 지역을 여행했는지 추정할 수 있습니다. 경로와 사진을 전송하지 않습니다. 앱은 파일의 SHA-256을 확인한 뒤 기기의 앱 전용 폴더에 저장합니다. 여행 백업에는 이 파일을 넣지 않습니다.

**인터넷 상세 지도**를 켜면 재생을 멈추고 지도를 볼 때 OpenFreeMap에서 현재 화면의 지도를 받습니다. 기존 버전에서 테마 상세 지도를 허용했다면 이 설정이 기본 지도에도 적용됩니다.

On manual download or optional automatic preparation, GitHub and its delivery servers receive the IP address and coarse region IDs. Those IDs can reveal a general area. The phone selects the regions locally and sends neither the track nor the photos. The app verifies the files, keeps them in private storage and excludes them from trip backups. Remove them through the offline map panel.

When enabled, street detail requests visible vector tiles from OpenFreeMap while playback is paused. Consent previously granted for theme detail also applies to the default map.

## 7.0.0 · 경로 상세 지도 / Saved route detail

**경로 상세 지도 저장**에서 전송 안내를 확인하고 동의하면 [OpenFreeMap](https://openfreemap.org/)에 선택한 타일의 확대 단계와 좌표, IP 주소가 전달됩니다. 이 요청들을 조합하면 이동 경로나 방문지를 추정할 수 있습니다. 사진, 일기, 원본 타임라인은 전송하지 않습니다. 저장된 타일은 앱 전용 공간에서 여러 여행이 함께 쓰며 **상세 지도 관리**에서 삭제할 수 있습니다. 여행당 최대 1,024개를 선택합니다. 한 회에 최대 192개, 24 MiB까지 처리하고 앱 전체에서 최대 128 MiB의 지도를 보관합니다. 재생용 이미지 캐시는 별도로 최대 24 MiB까지 저장합니다. 해안선 자동 준비와 일시정지 중의 지도 요청은 별도 설정입니다.

Manual downloads require confirmation. Automatic downloads require a separate opt-in. OpenFreeMap receives tile coordinates, zoom levels and your IP address. The requests may reveal stops and parts of the route. They do not contain your photos, journal text or source timeline. The app plans for up to 1,024 tiles per trip, processes up to 192 tiles and 24 MiB per pass and stores up to 128 MiB in private map storage across trips. A separate cache holds up to 24 MiB of rendered tiles. Removing tiles under **상세 지도 관리** affects every trip using those tiles. The controls for regional coastline downloads and visible-area browsing are separate.

## 18.0.0 · 정밀 지도 자동 저장 / Automatic detail downloads

**Wi-Fi에서 정밀 지도 자동 저장**은 처음에는 꺼져 있습니다. 켜면 일기를 열 때 재생을 멈춘 동안 종량제가 아닌 Wi-Fi에서 경로 주변 지도 구역을 준비합니다. OpenFreeMap은 IP 주소와 구역 번호로 여행 경로를 추정할 수 있습니다. 사진이나 일기, 원본 GPS 파일은 이 요청에 포함하지 않습니다. 저장한 지도는 여행 간 공유합니다. 저장 공간에서 지도 자료를 정리하면 자동 저장도 꺼집니다. 지도 설정에서 수동으로 요청하는 다운로드와 현재 화면의 인터넷 상세 지도는 별도 기능입니다.

Automatic detailed map downloads are off by default. When enabled, opening a diary while playback is stopped can request tiles around the route on unmetered Wi-Fi. OpenFreeMap receives the IP address and tile coordinates, which may reveal the itinerary. These requests contain no photos, diary text or original GPS files. Saved map data is shared across trips. Clearing downloaded maps turns off this option. Manual downloads and the visible-map switch have separate controls.

## 19.0.0 · 타임라인 재분석과 긴 여행 / Route review and long trips

선택한 JSON을 기기에서 읽습니다. 경로 변경을 적용하면 앱 전용 저장소에 직전 이동 구간을 보관합니다. 경로를 복원하거나 여행을 영구 삭제하면 이 사본도 삭제됩니다. 지도에서 길을 찾을 때는 이미 저장한 자료만 사용합니다. **긴 여행 지도 이어받기**는 별도 동의 후 종량제가 아닌 Wi-Fi에서 최대 6회까지 이어서 받습니다.

The app reads the selected JSON on your device. Applying changes keeps one previous route in private app storage. Restoring the route or permanently deleting the trip removes that copy. Path matching uses saved map data. The separate **긴 여행 지도 이어받기** switch allows up to six consecutive download passes on unmetered Wi-Fi.
