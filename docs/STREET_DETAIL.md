# Street detail in journey maps

Both map renderers and video export read the same XYZ vector tiles. The app includes small offline extracts for parts of Manhattan and central Seoul. Other places use the journey’s saved tiles and the local map cache. The route planner samples recorded walking, running and cycling positions around the world. It skips recording gaps and flights. Buildings and paths depend on local data coverage. Zooming out blends street detail into the regional terrain.

On unmetered Wi-Fi, the open diary automatically prepares other areas while playback is stopped unless the user has opted out or selected offline mode. For manual control, open **오프라인 지도 → 여행 경로 상세 지도** in the diary. A one-time download and Wi-Fi preparation are separate options. OpenFreeMap receives the requested tile IDs and the device IP. Playback and export can use saved coverage without a connection. Removing downloads leaves the bundled data in place.

## Coverage during playback and export

The renderer checks the full view before drawing a level. A missing corner, an unreadable tile or a download in progress leaves the last complete level available. If no detailed level covers the view, the regional map fills the frame. The same rule applies to downloaded maps and the bundled examples. At the date line the check wraps longitude only.

In 3D the texture includes extra space for camera movement. The renderer projects the visible screen onto the ground and checks the resulting bounds on every frame. This lets it show a complete street layer even when some of the offscreen texture has no data.

Run `CameraTilesTest` and `StreetDetailAndroidTest` to check missing cells, exact edges, local files and cache integrity. For a visual check run `ChartAndroidTest#streetAndTerrain` with `-e harbor true` on an offline emulator. Repeat with `-e liveStreets true` to exercise asynchronous rendering. Inspect frames 9, 18 and 27 of each synthetic harbor path in `street-scale`.

Those two paths exercise walking and driving camera scales over water. For a public screenshot, use `VehicleRenderAndroidTest#seedGuide` with `-e guide true -e harbor true` on a disposable emulator. Open **New York Harbor**, pause the full-screen replay at five seconds and verify that it shows a ferry approaching Liberty Island.

## Offline data

The files in `app/src/main/assets/streets/` are unmodified Mapbox vector tiles, repackaged with gzip. They come from [OpenFreeMap](https://openfreemap.org/) using [© OpenMapTiles](https://openmaptiles.org/). Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), distributed under the [Open Database License 1.0](https://opendatacommons.org/licenses/odbl/1-0/). These data files are separate from the software license. The machine-readable tile data is provided directly in this directory. Use `gzip -dc` to read a tile. Filenames use `zoom-x-y.mvt.gz`.

The source revision, public bounding boxes, zoom range and packaging steps are in [the build script](../tools/build_street_samples.py). Run it with Python 3 and curl from a clean repository root without the tile files to rebuild. No personal itinerary is used.


## Lossless map cache

The corresponding files under `app/src/main/assets/street-ink/` store the default map pixels and label anchors produced by the Android vector renderer. They are derived from the tiles credited above. The APK still contains the vector data for the other palettes. Local downloads take precedence.

To regenerate after changing a tile or the renderer, run `StreetDetailAndroidTest#generateStreetInk` with instrumentation argument `buildInk=yes` on a little-endian Android emulator. Copy only the output `street-ink/*.ink` from the app’s external files directory into the asset directory. Rebuild and run `StreetDetailAndroidTest#everyBundledCellCanBeDecoded` to compare every bitmap and ordered anchor list with the vector renderer.
