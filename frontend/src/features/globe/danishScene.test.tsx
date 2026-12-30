import { cleanup, fireEvent, render } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { CameraPresetBar } from './CameraPresetBar';
import {
  buildFlyToOptions,
  CAMERA_FLY_DURATION_SECONDS,
  DANISH_CAMERA_PRESETS,
  findPresetById,
  MAX_FLY_DURATION_SECONDS,
  resolveTerrainConfig,
} from './danishPresets';

afterEach(() => {
  cleanup();
});

describe('Danish 3D scene camera presets and terrain (1.6.2)', () => {
  it('provides Roskilde, Kastrup, Esbjerg, Tyra East, and Denmark presets within Danish bounds', () => {
    const ids = DANISH_CAMERA_PRESETS.map((p) => p.id);
    expect(ids).toEqual(['denmark', 'roskilde', 'kastrup', 'esbjerg', 'tyra']);

    for (const preset of DANISH_CAMERA_PRESETS) {
      expect(preset.latitude).toBeGreaterThanOrEqual(53.0);
      expect(preset.latitude).toBeLessThanOrEqual(58.0);
      expect(preset.longitude).toBeGreaterThanOrEqual(4.0);
      expect(preset.longitude).toBeLessThanOrEqual(14.0);
    }
  });

  it('guarantees every camera preset arrives within 3 seconds', () => {
    expect(CAMERA_FLY_DURATION_SECONDS).toBeGreaterThan(0);
    expect(CAMERA_FLY_DURATION_SECONDS).toBeLessThanOrEqual(MAX_FLY_DURATION_SECONDS);

    for (const preset of DANISH_CAMERA_PRESETS) {
      const options = buildFlyToOptions(preset);
      expect(options.duration).toBeLessThanOrEqual(3.0);
      expect(options.duration).toBeGreaterThan(0);
      expect(options.destination).toBeDefined();
      expect(options.orientation.roll).toBe(0);
    }

    expect(() => buildFlyToOptions(findPresetById('roskilde'), 3.5)).toThrow(/duration/i);
  });

  it('reaches every preset by keyboard shortcut (0-4) and by button click while ignoring form inputs', () => {
    const onSelect = vi.fn();
    const { getByRole } = render(
      <div>
        <input aria-label="Filter input" />
        <CameraPresetBar activePresetId="denmark" onSelectPreset={onSelect} />
      </div>
    );

    // Direct keyboard shortcuts: 1=Roskilde, 2=Kastrup, 3=Esbjerg, 4=Tyra, 0=Denmark.
    fireEvent.keyDown(window, { key: '1' });
    fireEvent.keyDown(window, { key: '2' });
    fireEvent.keyDown(window, { key: '3' });
    fireEvent.keyDown(window, { key: '4' });
    fireEvent.keyDown(window, { key: '0' });

    expect(onSelect.mock.calls.map((c) => c[0].id)).toEqual([
      'roskilde',
      'kastrup',
      'esbjerg',
      'tyra',
      'denmark',
    ]);

    // Typing inside an <input> must NOT hijack camera shortcuts.
    onSelect.mockClear();
    const input = getByRole('textbox', { name: 'Filter input' });
    fireEvent.keyDown(input, { key: '3' });
    expect(onSelect).not.toHaveBeenCalled();

    // Accessible button activation also selects preset.
    fireEvent.click(getByRole('button', { name: /Tyra East/i }));
    expect(onSelect).toHaveBeenCalledWith(findPresetById('tyra'));
  });

  it('defaults terrain to offline WGS-84 ellipsoid and forbids Cesium Ion cloud URLs', () => {
    const defaultTerrain = resolveTerrainConfig({});
    expect(defaultTerrain.mode).toBe('ellipsoid');
    expect(defaultTerrain.url).toBeNull();

    const localTerrain = resolveTerrainConfig({ VITE_TERRAIN_URL: '/terrain/denmark' });
    expect(localTerrain.mode).toBe('local-quantized-mesh');
    expect(localTerrain.url).toBe('/terrain/denmark');

    expect(() =>
      resolveTerrainConfig({ VITE_TERRAIN_URL: 'https://assets.ion.cesium.com/1' })
    ).toThrow(/forbidden/i);
  });
});
