#!/usr/bin/env python3
"""Downloads recorded helicopter flights over Denmark, and the weather of those days (Sub-Task 3.4.5).

Usage:  python3 infra/scripts/fetch-recorded-traffic.py data/recordings 2026-09-01 [more days]

For every day, this writes <directory>/<day>/<address>.json, one trace for each helicopter in the
format of readsb, and <directory>/<day>/weather.json with the observations of DMI.

ADS-B Exchange offers the first day of every month free of charge for testing and evaluation. Other
days are not available. The traces show what real people did, so they stay on your computer:
/data/ is ignored by git. Publish only totals.
"""

import concurrent.futures
import gzip
import json
import pathlib
import sys
import urllib.error
import urllib.request

TRAFFIC = "https://samples.adsbexchange.com"
WEATHER = "https://opendataapi.dmi.dk/v2/metObs/collections/observation/items"
# The stations of WeatherCatalogService, and what the terrain warnings need from them.
STATIONS = ["06180", "06170", "06080", "06052"]
PARAMETERS = ["pressure_at_sea", "wind_speed", "wind_dir"]
SOUTH, NORTH, WEST, EAST = 54.4, 57.95, 3.0, 15.3
ROTORCRAFT = "A7"
DOWNLOADS_AT_ONCE = 5


def get(url):
    """Returns the content, or None if there is none."""
    request = urllib.request.Request(url, headers={"Accept-Encoding": "gzip", "User-Agent": "python"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                content = response.read()
            return gzip.decompress(content) if content[:2] == b"\x1f\x8b" else content
        except urllib.error.HTTPError as error:
            if error.code in (403, 404):
                return None
            if attempt == 2:
                raise
        except OSError:
            if attempt == 2:
                raise


def helicopters_at(day, time):
    """Addresses of the helicopters over Denmark in one picture of the whole world."""
    content = get(f"{TRAFFIC}/readsb-hist/{day.replace('-', '/')}/{time}Z.json.gz")
    if content is None:
        return set()
    return {
        aircraft["hex"]
        for aircraft in json.loads(content)["aircraft"]
        if aircraft.get("category") == ROTORCRAFT
        and not aircraft["hex"].startswith("~")
        and SOUTH < aircraft.get("lat", 0) < NORTH
        and WEST < aircraft.get("lon", 0) < EAST
    }


def save_trace(directory, day, address):
    content = get(
        f"{TRAFFIC}/hires-traces/{day.replace('-', '/')}/{address[-2:]}/trace_full_{address}.json"
    )
    if content is None:
        return 0
    (directory / day / f"{address}.json").write_bytes(content)
    return 1


def save_weather(directory, day):
    observations = []
    for station in STATIONS:
        for parameter in PARAMETERS:
            content = get(
                f"{WEATHER}?stationId={station}&parameterId={parameter}"
                f"&datetime={day}T00:00:00Z/{day}T23:59:59Z&limit=300"
            )
            for feature in json.loads(content)["features"]:
                properties = feature["properties"]
                observations.append(
                    {key: properties[key] for key in ("stationId", "parameterId", "observed", "value")}
                )
    if not observations:
        raise SystemExit(f"DMI has no weather for {day}")
    (directory / day / "weather.json").write_text(json.dumps(observations))


def main():
    if len(sys.argv) < 3:
        raise SystemExit(__doc__)
    directory, days = pathlib.Path(sys.argv[1]), sys.argv[2:]
    if any(not day.endswith("-01") for day in days):
        raise SystemExit("Only the first day of a month is free of charge")
    for day in days:
        (directory / day).mkdir(parents=True, exist_ok=True)
        save_weather(directory, day)
    with concurrent.futures.ThreadPoolExecutor(DOWNLOADS_AT_ONCE) as pool:
        pictures = [
            pool.submit(helicopters_at, day, f"{hour:02}{minute}00")
            for day in days
            for hour in range(5, 21)
            for minute in ("00", "30")
        ]
        addresses = set().union(*(picture.result() for picture in pictures))
        traces = [pool.submit(save_trace, directory, day, a) for day in days for a in sorted(addresses)]
        saved = sum(trace.result() for trace in traces)
    print(f"{len(addresses)} helicopters, {saved} traces in {directory}")


if __name__ == "__main__":
    main()
