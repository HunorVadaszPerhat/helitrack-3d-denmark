import { useEffect } from 'react';
import {
  DANISH_CAMERA_PRESETS,
  findPresetByShortcut,
  type CameraPreset,
  type DanishPresetId,
} from './danishPresets';

interface CameraPresetBarProps {
  activePresetId: DanishPresetId;
  onSelectPreset: (preset: CameraPreset) => void;
}

/**
 * Keyboard-accessible camera preset toolbar for Roskilde, Kastrup, Esbjerg, Tyra East, and
 * Denmark overview (Sub-Task 1.6.2).
 *
 * Operators can jump to any preset via number keys 0-4 (when not typing in a form field) or via
 * standard Tab + Enter/Space navigation.
 */
export function CameraPresetBar({ activePresetId, onSelectPreset }: CameraPresetBarProps) {
  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.altKey || event.ctrlKey || event.metaKey) {
        return;
      }
      const target = event.target as HTMLElement | null;
      const tag = target?.tagName?.toLowerCase();
      if (tag === 'input' || tag === 'textarea' || tag === 'select' || target?.isContentEditable) {
        return;
      }
      const matched = findPresetByShortcut(event.key);
      if (matched) {
        event.preventDefault();
        onSelectPreset(matched);
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => {
      window.removeEventListener('keydown', handleKeyDown);
    };
  }, [onSelectPreset]);

  return (
    <div className="ht-preset-bar" role="toolbar" aria-label="Danish camera presets">
      {DANISH_CAMERA_PRESETS.map((preset) => {
        const active = preset.id === activePresetId;
        return (
          <button
            key={preset.id}
            type="button"
            className={active ? 'ht-preset-btn ht-preset-btn-active' : 'ht-preset-btn'}
            aria-pressed={active}
            title={`${preset.description} (Shortcut: ${preset.shortcutKey})`}
            onClick={() => onSelectPreset(preset)}
          >
            <kbd className="ht-kbd">{preset.shortcutKey}</kbd>
            <span>{preset.label}</span>
            <span className="ht-preset-icao">{preset.icaoCode}</span>
          </button>
        );
      })}
    </div>
  );
}
