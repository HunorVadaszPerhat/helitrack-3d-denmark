# Local Offline Imagery Tile Folder

Place standard XYZ PNG map tiles in this folder using the layout:

```text
frontend/public/tiles/{z}/{x}/{y}.png
```

Then configure the frontend to use local XYZ tiles instead of bundled NaturalEarthII or remote imagery:

```bash
VITE_IMAGERY_MODE=local-xyz
VITE_IMAGERY_URL_TEMPLATE=/tiles/{z}/{x}/{y}.png
```

No third-party network call or Cesium Ion access token is required.
