import { describe, expect, it } from 'vitest';
import { Identity } from '../../api/generated/model';
import { symbolCode, trackSymbol, type SymbolTrack } from './trackSymbol';

function track(identity: Identity, extra: Partial<SymbolTrack> = {}): SymbolTrack {
  return { aircraftClass: 'HELICOPTER', provenance: 'LIVE', identity: { identity }, ...extra };
}

const svg = (image: string) => decodeURIComponent(image.slice(image.indexOf(',') + 1));
const withoutColour = (image: string) => svg(image).replace(/(fill|stroke)="[^"]*"/g, '');

describe('APP-6 track symbols (3.3.3, HT-HMI-02)', () => {
  it('builds the 20-digit code: identity, simulation and helicopter', () => {
    expect(symbolCode(track('FRIEND'))).toBe('10030100001202000000');
    expect(symbolCode(track('SUSPECT', { provenance: 'SIMULATED' }))).toBe('10250100001202000000');
    expect(symbolCode(track('UNKNOWN', { aircraftClass: 'UNKNOWN' }))).toBe('10010100000000000000');
  });

  it('gives each identity its own shape, so that colour is not needed', () => {
    const shapes = Object.values(Identity).map((id) => withoutColour(trackSymbol(track(id)).image));
    expect(new Set(shapes).size).toBe(4);
  });

  it('marks simulated tracks in the symbol itself', () => {
    const live = trackSymbol(track('NEUTRAL')).image;
    const simulated = trackSymbol(track('NEUTRAL', { provenance: 'SIMULATED' })).image;
    expect(svg(simulated)).toMatch(/>S<\/text>/);
    expect(svg(live)).not.toContain('<text');
  });

  it.each(Object.values(Identity))('%s: twice the pixels at 200%% zoom, same size', (identity) => {
    const moving = track(identity, { trueTrackDegrees: 276 });
    const at100 = trackSymbol(moving, 1);
    const at200 = trackSymbol(moving, 2);
    const imageWidth = (image: string) => Number(/width="([\d.]+)"/.exec(svg(image))![1]);

    expect(at200.width).toBeCloseTo(at100.width, 0);
    expect(at200.height).toBeCloseTo(at100.height, 0);
    expect(imageWidth(at200.image) / imageWidth(at100.image)).toBeCloseTo(2, 1);
    expect(Math.min(at100.width, at100.height)).toBeGreaterThanOrEqual(32);
  });

  it('reuses the image for small changes of direction', () => {
    const image = (trueTrackDegrees: number) =>
      trackSymbol(track('FRIEND', { trueTrackDegrees })).image;
    expect(image(88)).toBe(image(92));
    expect(image(358)).toBe(image(0));
    expect(image(90)).not.toBe(image(180));
  });
});
