#!/usr/bin/env python3
"""Builds the coarse terrain with which the published nuisance rate is measured (Sub-Task 3.4.5).

Usage:  pip install rasterio==1.4.3 numpy crc32c
        python3 infra/scripts/fetch-coarse-terrain.py data/coarse-terrain

FOR MEASUREMENTS ONLY, NOT FOR WARNINGS. The source has one height for 30 m and can be too low, so
it does not meet HT-TWS-02. For warnings, use the Danish height model (docs/runbooks/elevation-data.md).
It is used here because everybody can get it without an account, and so repeat the measurement.

Sources: GEDTM30, the ground without trees and houses (OpenGeoHub, CC BY 4.0). It has heights for the
sea as well, so the Copernicus DEM GLO-30 (ESA) tells what is sea. Sea is left unknown.
"""

import concurrent.futures
import math
import os
import pathlib
import struct
import sys
import tempfile
import urllib.error
import urllib.request

import crc32c
import numpy as np
import rasterio
from rasterio.transform import from_origin
from rasterio.warp import transform
from rasterio.windows import from_bounds

GROUND = (
    "/vsicurl/https://s3.opengeohub.org/global/edtm/"
    "gedtm_rf_m_30m_s_20060101_20151231_go_epsg.4326.3855_v20250611.tif"
)
SURFACE = "https://copernicus-dem-30m.s3.amazonaws.com/{0}/{0}.tif"
# One tile is one degree. East of 13 degrees only Bornholm is Danish.
TILES = [(n, e) for n in range(54, 58) for e in range(8, 16) if e < 13 or n in (54, 55)]
# The blocks of 10 km, in ETRS89 / UTM 32N: Jutland to Zealand, and Bornholm.
BLOCKS = [(e, n) for e in range(43, 75) for n in range(604, 642)]
BLOCKS += [(e, n) for e in range(85, 91) for n in range(608, 617)]
# The format of TerrainBlockFiles.
MAGIC, UNKNOWN, CELLS = 0x48544731, -32768, 1000

tiles = {}


def load_tile(tile):
    """Heights in metres with NaN for the sea, or None if the tile has no land."""
    north, east = tile
    name = f"Copernicus_DSM_COG_10_N{north:02}_00_E{east:03}_00_DEM"
    with tempfile.NamedTemporaryFile(suffix=".tif") as file:
        try:
            with urllib.request.urlopen(SURFACE.format(name), timeout=90) as response:
                file.write(response.read())
        except urllib.error.HTTPError as error:
            if error.code in (403, 404):
                return None
            raise
        file.flush()
        with rasterio.open(file.name) as source:
            surface = source.read(1)
    with rasterio.open(GROUND) as source:
        window = from_bounds(east, north, east + 1, north + 1, source.transform)
        heights = source.read(1, window=window.round_offsets().round_lengths()).astype("f4") / 10
    rows = np.arange(heights.shape[0]) * surface.shape[0] // heights.shape[0]
    columns = np.arange(heights.shape[1]) * surface.shape[1] // heights.shape[1]
    heights[(surface[np.ix_(rows, columns)] == 0) | (heights < -50) | (heights == 0)] = np.nan
    return heights


def heights_at(longitudes, latitudes):
    found = np.full(longitudes.shape, np.nan)
    for (north, east), heights in tiles.items():
        inside = (np.floor(latitudes) == north) & (np.floor(longitudes) == east)
        if inside.any():
            rows, columns = heights.shape
            to_cell = ~from_origin(east, north + 1, 1 / columns, 1 / rows)
            column, row = to_cell * (longitudes[inside], latitudes[inside])
            found[inside] = heights[
                np.clip(row.astype(int), 0, rows - 1), np.clip(column.astype(int), 0, columns - 1)
            ]
    return found


def write_block(directory, block):
    """Every cell gets the highest of its four corners. Returns 1 if the block has land."""
    east, north = block
    x, y = np.meshgrid(
        east * 10_000 + 10 * np.arange(CELLS + 1), north * 10_000 + 10 * np.arange(CELLS + 1)
    )
    longitudes, latitudes = transform("EPSG:25832", "EPSG:4326", x.ravel(), y.ravel())
    corners = heights_at(np.array(longitudes), np.array(latitudes)).reshape(x.shape)
    corners = np.where(np.isnan(corners), -math.inf, corners)
    highest = np.maximum.reduce(
        [corners[:-1, :-1], corners[1:, :-1], corners[:-1, 1:], corners[1:, 1:]]
    )
    land = np.isfinite(highest)
    if not land.any():
        return 0
    decimetres = np.full(highest.shape, UNKNOWN)
    decimetres[land] = np.ceil(highest[land] * 10)
    content = struct.pack(">iii", MAGIC, east, north) + decimetres.astype(">i2").tobytes()
    file = directory / f"terrain_10km_{north}_{east}.bin"
    file.write_bytes(content + struct.pack(">I", crc32c.crc32c(content)))
    return 1


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    directory = pathlib.Path(sys.argv[1])
    directory.mkdir(parents=True, exist_ok=True)
    os.environ.update(GDAL_DISABLE_READDIR_ON_OPEN="EMPTY_DIR")
    with concurrent.futures.ThreadPoolExecutor(6) as pool:
        for tile, heights in zip(TILES, pool.map(load_tile, TILES)):
            if heights is not None:
                tiles[tile] = heights
        print(f"{len(tiles)} tiles loaded", flush=True)
        written = sum(pool.map(lambda block: write_block(directory, block), BLOCKS))
    print(f"{written} blocks in {directory}. For measurements only, not for warnings.")


if __name__ == "__main__":
    main()
