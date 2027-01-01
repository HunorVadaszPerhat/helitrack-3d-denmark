# Elevation Data Runbook

Builds the 10 m terrain grid for terrain warnings from the Danish height model (Sub-Task 3.4.1, `HT-TWS-02`).

> **Training project — not for navigation.**

```text
Danish height model  ->  build  ->  terrain grid          ->  check
GeoTIFF, 0.4 m           keeps the highest point    10 m, 2 MB per 10 x 10 km   1,000 random cells
```

The search of Sub-task 3.4.2 reads this grid. The backend itself does not load it yet; that comes with the terrain warnings in 3.4.3.

## 1. Get the data

The terrain model (DHM/Terræn) is free, but you need your own account at [Datafordeleren](https://datafordeler.dk). Download it as **GeoTIFF files** at the full 0.4 m, for a small area first. Unpack them into `data/dhm/`; subdirectories are fine.

- **Do not use a reduced or resampled version**, and do not ask a map service (WCS) for a coarser size. The highest points are then already lost, and the check cannot notice it.
- Never commit the data or your key. Git ignores `data/`.
- Credit the source wherever the grid is used: *Contains data from Klimadatastyrelsen, Danmarks Højdemodel, CC BY 4.0*. Check the current terms when you download.

> These steps have not been tried with an account. The agency moved the service at the end of 2026, so follow its current instructions if they differ.

## 2. Build the grid

From the repository root:

```bash
(cd backend && ./mvnw -DskipTests package)

terrain() {
  java -Dloader.main=dk.helitrack.elevation.ElevationPipelineMain \
    -cp backend/target/helitrack-backend-0.1.0-SNAPSHOT.jar \
    org.springframework.boot.loader.launch.PropertiesLauncher "$@"
}

terrain build data/dhm data/terrain
```

```text
100 source files, 1 blocks of 10 km written, 0 problems, 4.5 s
```

You can add more areas later with the same command. Run one build at a time. To replace an old survey, build into a new directory, because a build never lowers a cell.

## 3. Check it

```bash
terrain check data/dhm data/terrain
```

```text
PASSED: 1000 of 1000 cells checked, 0 with a source height above the grid, grid at most 0.10 m above the source (seed 42)
```

A third and fourth argument set the number of cells and the seed, to repeat a check exactly. Both commands return 0 only if everything is fine.

## Troubleshooting

| Message | Meaning |
|---|---|
| `not supported: compression …`, `BigTIFF` or `more than 100 million pixels` | Convert or split the file without changing its heights, for example `gdal_translate -co COMPRESS=DEFLATE -co PREDICTOR=3 in.tif out.tif`. Do not use `-tr`, `-outsize` or `-r`. |
| `not supported: projection …` | The file is not in ETRS89 / UTM 32N (EPSG:25832). Download it in that projection. Do not convert it: that mixes neighbouring heights. |
| `not a height in Denmark` | The file has an impossible height, often a no-data value that it does not declare. The whole file was left out. |
| `damaged` | Download the file again. |
| `TOO LOW … grid unknown` | The file was not built into the grid, or only with problems. Run `build` again. |
| `TOO LOW … grid 41.3 m` | The grid is lower than its source. Do not use it. Build it again, and report the seed if it stays. |
| `grid at most … above the source` is much more than 0.1 m | The grid also holds another survey, or source pixels lie across the cells. Safe, but warnings come earlier. |
