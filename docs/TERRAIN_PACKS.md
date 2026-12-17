# Offline terrain packs

The app automatically downloads public Mapzen Terrarium tiles over HTTPS for ground
travel corridors and visits. Wi-Fi is the default; mobile data requires selection.
Whole Timeline files and photos are never uploaded, but the provider sees tile
regions and the connection IP. Downloaded grids are shared between journeys.

Storage defaults to 200 MB, adjustable to 100/200/500 MB. Pin a journey with
**Keep this journey offline** to protect it from automatic eviction. Unpinned
regions are removed oldest-first. Downloads resume at verified tile boundaries.
Clear temporary terrain pauses the current journey before removing unpinned tiles.

A trip uses at most 256 tiles (zoom 12 down to 7 for long routes), resampled to
65×65 signed metre grids with missing values preserved, GZIP and SHA-256 validation.
Source tile responses are capped at 1 MB; decoded PNGs must be 256×256. A single
checksum detects local corruption, not malicious replacement by a trusted provider.
Tile borders are averaged; GPS height is not mixed into a partially covered DEM route.
Terrain is frozen while playing and refreshed when paused. Export takes a disk snapshot.

Bundled/imported grids are the fallback when no downloaded grids are present;
they are not layered over a partial automatic set, avoiding conflicting meshes.

The bundled **Grand Canyon South Rim** grid uses real elevation samples from
[Mapzen Terrain Tiles on AWS](https://registry.opendata.aws/terrain-tiles/),
accessed 2026-09-15. US terrain data: Mapzen / USGS 3DEP (formerly NED), GMTED2010
and SRTM, courtesy of the U.S. Geological Survey. The sample route is an
**illustrative route**, not a recorded journey or a verified road alignment.

Attribution/source terms:
https://github.com/tilezen/joerd/blob/master/docs/attribution.md

World artwork is rendered from the existing Natural Earth public-domain polygons.

## Import

Open a trip → **3D • Terrain** → **Advanced: import terrain file**. Pick a `.terrain.json`
file. The bundled region and up to three imported regional grids are held locally.
Imported packs can be removed from the same dialog. Original trips are not removed.

Format version 1 is a WGS84 latitude/longitude grid with north-to-south rows and
west-to-east columns. Required fields:

```json
{
  "version": 1,
  "name": "Example region",
  "attribution": "Data provider and required attribution",
  "verticalDatum": "Named source vertical datum",
  "north": 36.2, "south": 36.0,
  "west": -112.2, "east": -112.0,
  "rows": 2, "columns": 2,
  "heights": [1800.0, 1850.0, 1790.0, null]
}
```

Heights are meters; `null` means missing data. A cell with a missing corner is not
interpolated. Bounds cannot cross the date line; use separate regional packs.
Limits: 4 MB per file, at most 257×257 samples, at most 10° per side. These keep
untrusted input and GPU geometry bounded. A SHA-256-derived filename identifies
the validated canonical contents; it does not authenticate the source provider.

## Build another region on a computer

Install Python and Pillow, then run:

```sh
python tools/build_3d_assets.py --bounds NORTH SOUTH WEST EAST --name "Region" --output region.terrain.json
```

This **developer-side command uses the internet** to download public elevation
tiles. Review the source-specific attribution
before redistributing a region outside the United States. The builder records
source tile URLs and SHA-256 hashes next to the output.

## Accuracy limits

Terrain surface height is not measured vehicle altitude. Rendering uses DEM height
where available so that the path and terrain share the same datum. GPS and DEM
vertical datums are not combined. Isolated recorded altitude impulses are rejected
by the shared route preparation, but road matching, bridge decks, tunnel paths,
and reliable correction of GPS errors along a cliff remain future work.

Outside available grids, a globe is shown without detailed relief. Flight height
without recorded altitude is a visual arc only and is not reported as a measurement.


## 6.0.0 · Regional shorelines

At close scales, optional [regional files and builder](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/tag/charts-v1.0.0) supply shorelines, lakes and river lines from [GSHHG 2.3.7](https://www.soest.hawaii.edu/pwessel/gshhg/) by Paul Wessel and Walter H. F. Smith, with WDBII rivers. See the source notice and LGPL license in [assets/charts](../app/src/main/assets/charts/). The app uses a 16 by 16 Mercator grid. Each region contains 256 indexed cells. Coordinates wrap at the antimeridian. At wider scales the renderer blends back to bundled geography. Administrative boundaries remain generalized. These data are unsuitable for navigation.
