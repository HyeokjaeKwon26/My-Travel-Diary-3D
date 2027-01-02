# Traveler - 오프라인 벡터 베이스맵 출처 및 생성 사양 (Basemap Sources & Specification)

[12.0.0 빌드 97의 위성 자료와 기본 지도](earth-surface.md)

본 문서는 Traveler 애플리케이션에 내장된 오프라인 벡터 베이스맵의 원천 데이터셋, 라이선스, SHA-256 체크섬 및 생성 파이프라인을 기술합니다.

## 3D 지도 표면 (1.0.0-rc2)

`tools/build_3d_cartography.py`는 기존 1:10m 지역 지도와 Natural Earth 도로·강·도시 영역을 함께 변환합니다. 원천은 `nvkelso/natural-earth-vector`의 고정 커밋이며 URL과 SHA-256은 [cartography-sources.json](verification-3d/cartography-sources.json)에 기록합니다. 라이선스는 [Natural Earth public domain](https://www.naturalearthdata.com/about/terms-of-use/)입니다.

생성물 `app/src/main/assets/basemap_3d.bin.gz`는 미리 투영한 좌표를 저장합니다. AAPT가 gzip을 풀어 APK에는 `assets/basemap_3d.bin`으로 패키징합니다. 앱은 이를 한 번 읽어 메모리에 보관하고, 화면 주변만 최대 2048×2048 텍스처 한 장으로 그립니다. 같은 지도가 3D 지형과 영상에 적용되며 휴대폰에서 별도로 지도 파일을 다운로드하지 않습니다.

자료는 지역 단위 참고 지도이며 모든 골목길이나 최신 도로를 담지 않습니다. 경로를 도로에 맞추는 기능도 아닙니다. 기존 고도 다운로드와 지도 표시는 독립적입니다.

---

## 1. 정책 및 원칙 (Zero-Network Policy)

* **100% 로컬 오프라인**:
  * 런타임에 외부 타일 서버, Mapbox/Google Maps 서버 요청, PMTiles/MBTiles 외부 다운로드를 일체 수행하지 않습니다.
  * 모든 지리 벡터(해안선, 호수, 국경선, 주/도 경계선, 주요 지명)는 APK 내 `assets/basemap_world.json`으로 번들링되어 제공됩니다.
* **검증된 퍼블릭 도메인 데이터셋만 사용**:
  * 전세계 지도 제작 표준 오픈 데이터인 **Natural Earth Vector Suite (1:110m / 1:50m)**의 공식 GeoJSON 소스 파일만을 사용하여 빌드 시점에 생성합니다.
  * 라이선스: **Public Domain (CC0 1.0 Universal)** — 상업적/비상업적 제한 없이 영구적 재배포 가능.

---

## 2. 원천 데이터셋 명세 (`tools/basemap_sources/`)

| 소스 파일명 | 원천 데이터셋 | 데이터 유형 | 용량 (Bytes) | SHA-256 체크섬 |
| :--- | :--- | :--- | :--- | :--- |
| `ne_110m_land.geojson` | Natural Earth 1:110m Land | 전세계 육지 다각형 및 해안선 | 138,160 | `0e386ce0d8b4b73b567d1dbbe68fbbdb56c0733d3c8c73d9e8eb3c56a8dbb83e` |
| `ne_110m_lakes.geojson` | Natural Earth 1:110m Lakes | 오대호, 카스피해, 빅토리아호 등 주요 수계 | 36,648 | `7ff15b6d9be7e4bb004cf8a48ef84cf9dc3175bb876ef48ae6673bfba80bfd03` |
| `ne_110m_admin_0_boundary_lines_land.geojson` | Natural Earth 1:110m Admin-0 | 전세계 국가 간 국경선 | 340,010 | `fefd784d193cf9cf2996e38e658ec3421396a583e7ffb2a0ebc7217e65158656` |
| `ne_110m_admin_1_states_provinces_lines.geojson` | Natural Earth 1:110m Admin-1 | 미국 50개 주, 캐나다 주/도 경계선 | 60,552 | `d12aa52a1ba763158022b78d2b7754b20dd676a6cfb16279f048d08595856fc8` |
| `ne_110m_populated_places_simple.geojson` | Natural Earth 1:110m Populated Places | 전세계 주요 도시 및 지역 거점 | 166,071 | `fe7df77e5e3057e937d10e0513e9a59b665dfd12a6730ef33fe73e35ef414757` |

---

## 3. 베이스맵 생성 및 검증 파이프라인

1. **생성 명령어**:
   ```bash
   python tools/generate_basemap.py
   ```
2. **무결성 검증 명령어**:
   ```bash
   python tools/generate_basemap.py --check
   ```
3. **최종 출력 에셋**:
   * 경로: `app/src/main/assets/basemap_world.json`
   * 용량: 약 461 KB
   * SHA-256: `ed086f9de291c3d45b87126c1d0e266ced2f05f113ce56160e6eb0a20e78c651`
   * 구성: 육지 다각형 (`land`), 주요 호수 (`lakes`), 국가 경계선 (`ADMIN_0`), 주/도 경계선 (`ADMIN_1`), 전세계 주요 도시 (`places`)


## Themed map layers

- [GeoNames](https://www.geonames.org/export/) provides the worldwide cities500 extract and the South Korea extract under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The app uses a subset of names, including Korean variants, and quantized coordinates. It ranks populated places, distinguishes summits, and indexes them at three scales. A map label indicates a geographic feature. Only a diary stop indicates a visit.
- [Natural Earth](https://www.naturalearthdata.com/) supplies administrative regions and country codes. The regional grid uses 0.02° cells, so borders and small islands are approximate. The app omits unresolved names.
- [NOAA NCEI ETOPO 2022](https://www.ncei.noaa.gov/products/etopo-global-relief-model) supplies 60 arc-second surface elevations. The app combines two scales of northwest illumination and compresses them into shaded relief tiles. This layer supplies color and lighting. It does not change recorded altitudes or the path of the vehicle.
- The decorative grain for woodland, ridges, sand and urban areas is procedural. Individual marks do not locate specific trees, dunes, streets or buildings.

To regenerate these assets, run the following commands from the repository root with the Python dependencies listed in each script. The data builders verify input checksums. GeoNames publishes daily extracts, so a newer download needs an explicit --refresh and a review of name changes before updating the recorded hashes.

    python tools/build_places.py cache app/src/main/assets/places
    python tools/build_theme_geography.py cache app/src/main/assets
    python tools/build_ground_grain.py app/src/main/assets/environment

## Offline shorelines and optional river detail

Starting in 17.0, the app includes the shoreline and lake polygons at their original chart resolution in `charts/earth.coast`. Run `python tools/pack_coastlines.py PATH_TO_CHART_DIRECTORY` with all 256 chart files to rebuild it. Each of 65,536 cells is individually compressed. The original coordinates are preserved. Optional downloads add detailed rivers.

The [regional files and builder](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/tag/charts-v1.0.0) supply shorelines, lakes and river lines from [GSHHG 2.3.7](https://www.soest.hawaii.edu/pwessel/gshhg/) by Paul Wessel and Walter H. F. Smith, with WDBII rivers. See the source notice and LGPL license in [assets/charts](../app/src/main/assets/charts/). The app uses a 16 by 16 Mercator grid. Each region contains 256 indexed cells. Coordinates wrap at the antimeridian. At wider scales the renderer blends back to bundled geography. Administrative boundaries remain generalized. These data are unsuitable for navigation.

The regional city polygons describe built-up areas. The renderer clips their tint to the land it draws, so a coarse city polygon cannot fill a harbor. `CoastalCitiesAndroidTest` checks New York Harbor at two scales against the chart alone. The offline roads still show generalized connections. They can cross water or stop short of the shore. The linework cannot identify an exact pier, bridge or tunnel entrance.

## Offline replay names in 23.0.0

The app reads `places/replay.atlas` on the device. No track or photograph is required to generate the file. The index uses [Natural Earth](https://www.naturalearthdata.com/about/terms-of-use/) 1:10m Admin 1 states and provinces, marine areas, lakes, populated places and ports. Port positions provide proximity hints on ferry legs. The polygons are generalised and unsuitable for navigation. Shoreline, terrain and road layers are independent.

To rebuild, install pyshp and Shapely 2.1. Put the pinned ZIP archives named in `tools/build_replay_atlas.py` in a cache directory. Use the same Admin 1 archive and record order as `tools/build_places.py`. From the project root run `python tools/build_replay_atlas.py CACHE app/src/main/assets/places/replay.atlas`. The builder checks the archive hashes and uses the lakes already in `tools/basemap_sources`.

The locality index includes adapted [GeoNames](https://www.geonames.org/export/) names under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). `tools/localize_replay.py` matches GeoNames identifiers and encoded positions, excludes historical and colloquial alternatives, and includes Korean spellings for a limited set of New York area places. Run it against the 22.0.0 LOC2 file with the two specified archive snapshots. The snapshot hashes are checked because GeoNames updates these archives regularly.

## 24.0.0

[Street detail and build instructions](STREET_DETAIL.md) cover the public Manhattan and Seoul extracts and their derived display tiles. Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), [OpenFreeMap](https://openfreemap.org/) and [© OpenMapTiles](https://openmaptiles.org/).
