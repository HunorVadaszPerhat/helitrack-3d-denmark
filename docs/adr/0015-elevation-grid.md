# ADR 0015 — Elevation Grid: 10 m Cells That Keep the Highest Ground

- **Status:** Accepted
- **Date:** 2027-01-01
- **Sub-task:** 3.4.1 — Elevation pipeline (`HT-TWS-02`)

## Context
Terrain warnings need the ground height under and ahead of every aircraft, for 1,000 tracks within 250 ms (3.4.2). The Danish height model has a height every 0.4 m. That is 625 heights for each 10 m square, and far too much to search in flight.

Any reduction loses detail. The usual one, the average, cuts off hilltops, and the warning then comes too late.

## Decision
**Reduction.** Each cell of 10 by 10 m keeps the highest source height inside it.

- A source pixel that lies across the edge of a cell raises the cells on both sides.
- Heights are stored in decimetres and always rounded up, so the grid is at most 0.1 m too high, and never too low.
- A cell can only be raised. The order of the files does not matter, and a country can be built in parts.
- A cell without any source height is *unknown*. It is never treated as sea level.
- Heights below -100 m or above 1,000 m are mistakes. The whole file is then left out and named.

**Coordinates** stay as in the source: ETRS89 / UTM 32N and DVR90. Any conversion would mix neighbouring heights.

**Storage.** One file of 2 MB on disk for each block of 10 by 10 km, named as in the Danish square grid. A checksum and the key inside the file show damaged and misplaced files, and such a file is refused.

**Program.** `ElevationPipelineMain` runs on its own, like the surveillance gateway, and not in the backend. Besides `build` it has `check`, which compares random cells with the source.

**Own GeoTIFF reader.** It reads one band of 32-bit floating point heights, uncompressed, Deflate or LZW, with any predictor. Everything else is refused by name.

## Rejected Options
- **Average, nearest height or interpolation:** all of them can be lower than the real ground.
- **Raster in PostGIS**, the other option of the roadmap: the check needs heights from memory anyway, and the database would only add a step and a gigabyte to every backup.
- **One file for the whole country:** it would have to be rewritten for every added part.
- **GDAL:** a native library in the image, only for a program that runs once a year. We use it to write the test files, and to compare the results.
- **Java's own TIFF reader:** it cannot read floating point heights with a predictor, which is the usual way to compress them.
- **Already reduced products and resampling services:** nobody states that they keep the highest point.

## Consequences
- All of Denmark takes an estimated 600 files, about 1.2 GB.
- The grid is higher than the ground on slopes. Warnings on steep ground come early rather than late.
- The terrain model is the bare ground. **Trees, buildings, masts and turbines are not in it.** Turbines are checked separately (Feature 2.6). The surface model of the same agency has the same format and could be added to the same grid.
- The promise is about the source data. Ground that has changed since the survey is not covered.
- Lower ground in a newer survey does not lower the grid. To replace a survey, build into a new directory.
- Height above ground (2.4.4) still uses the coarse grid. The search of Sub-task 3.4.2 (ADR-0016) is the first to read the new one.

## Traceability
- `HT-TWS-02`: `TerrainBlockTest`, `ElevationPipelineTest`, and `check` on the real data.
- Next: 3.4.2 finds the highest ground along the predicted path.
