import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { loadHelicopterRigFromBuffer } from './helicopterModelPipeline';
import {
  applyRotorStateToRig,
  AW139_ROTOR_SPEC,
  createInitialRotorState,
  stepRotorAnimation,
} from './rotorAnimation';

const GLB_PATH = resolve(__dirname, '../../../public/models/helitrack-aw139.glb');

describe('Helicopter rotor animation (Sub-Task 2.8.3)', () => {
  it('rotates within 1% of commanded speed at 100% Nr and switches to blur disc at high speed', () => {
    let state = createInitialRotorState();
    const dt = 1 / 60;
    const frames = 60; // 1.000 s total

    for (let i = 0; i < frames; i++) {
      state = stepRotorAnimation(state, { mainPercentNr: 100 }, dt, AW139_ROTOR_SPEC);
    }

    const expectedMainRad = (AW139_ROTOR_SPEC.nominalMainRpm / 60) * Math.PI * 2;
    const expectedTailRad = (AW139_ROTOR_SPEC.nominalTailRpm / 60) * Math.PI * 2;

    const mainRelError = Math.abs(state.mainUnwrappedRad - expectedMainRad) / expectedMainRad;
    const tailRelError = Math.abs(state.tailUnwrappedRad - expectedTailRad) / expectedTailRad;

    expect(mainRelError).toBeLessThan(0.01);
    expect(tailRelError).toBeLessThan(0.01);
    expect(state.mainRpm).toBeCloseTo(AW139_ROTOR_SPEC.nominalMainRpm, 6);
    expect(state.tailRpm).toBeCloseTo(AW139_ROTOR_SPEC.nominalTailRpm, 6);

    // At 100% Nr, discrete blades hide and translucent blur discs activate to avoid wagon-wheel aliasing.
    expect(state.mainBladesVisible).toBe(false);
    expect(state.mainBlurDiscVisible).toBe(true);
    expect(state.mainBlurOpacity).toBeGreaterThan(0);
    expect(state.tailBladesVisible).toBe(false);
    expect(state.tailBlurDiscVisible).toBe(true);
  });

  it('stops rotation completely at 0% Nr with discrete blades visible and blur disc hidden', () => {
    let state = stepRotorAnimation(
      createInitialRotorState(),
      { mainPercentNr: 50 },
      0.5,
      AW139_ROTOR_SPEC
    );
    const angleBeforeStop = state.mainUnwrappedRad;
    const tailBeforeStop = state.tailUnwrappedRad;

    for (let i = 0; i < 60; i++) {
      state = stepRotorAnimation(state, { mainPercentNr: 0 }, 1 / 60, AW139_ROTOR_SPEC);
    }

    expect(state.mainOmegaRadPerSec).toBe(0);
    expect(state.tailOmegaRadPerSec).toBe(0);
    expect(state.mainUnwrappedRad).toBe(angleBeforeStop);
    expect(state.tailUnwrappedRad).toBe(tailBeforeStop);
    expect(state.mainBladesVisible).toBe(true);
    expect(state.mainBlurDiscVisible).toBe(false);
    expect(state.tailBladesVisible).toBe(true);
    expect(state.tailBlurDiscVisible).toBe(false);
  });

  it('drives the named rotor nodes of helitrack-aw139.glb directly', async () => {
    const raw = readFileSync(GLB_PATH);
    const rig = await loadHelicopterRigFromBuffer(
      raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength)
    );

    const highSpeed = stepRotorAnimation(createInitialRotorState(), { mainPercentNr: 100 }, 0.1);
    applyRotorStateToRig(rig, highSpeed);
    expect(rig.mainRotorHub.rotation.y).toBeCloseTo(highSpeed.mainAngleRad, 6);
    expect(rig.tailRotorHub.rotation.x).toBeCloseTo(highSpeed.tailAngleRad, 6);
    expect(rig.mainRotorBlades.visible).toBe(false);
    expect(rig.mainRotorBlurDisc.visible).toBe(true);

    const stopped = stepRotorAnimation(highSpeed, { mainPercentNr: 0 }, 0.1);
    applyRotorStateToRig(rig, stopped);
    expect(rig.mainRotorHub.rotation.y).toBeCloseTo(highSpeed.mainAngleRad, 6);
    expect(rig.mainRotorBlades.visible).toBe(true);
    expect(rig.mainRotorBlurDisc.visible).toBe(false);
  });
});
