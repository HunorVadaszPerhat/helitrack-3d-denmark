import type * as THREE from 'three';
import type { LoadedHelicopterRig } from './helicopterModelPipeline';

/** Helicopter-type nominal rotor parameters (Sub-Task 2.8.3). */
export interface RotorSpec {
  readonly nominalMainRpm: number;
  readonly nominalTailRpm: number;
  /** % Nr where translucent blur disc begins fading in. */
  readonly blurFadeStartPercent: number;
  /** % Nr where discrete blades hide to prevent the stroboscopic wagon-wheel effect. */
  readonly blurFullPercent: number;
  /** Maximum opacity of the high-speed rotor blur disc. */
  readonly maxBlurOpacity: number;
}

/** Nominal AW139-class offshore twin-engine helicopter rotor speeds (297 RPM main, 1,425 RPM tail). */
export const AW139_ROTOR_SPEC: RotorSpec = {
  nominalMainRpm: 297,
  nominalTailRpm: 1425,
  blurFadeStartPercent: 25,
  blurFullPercent: 60,
  maxBlurOpacity: 0.35,
};

/** Commanded main and tail rotor speeds as percentages of nominal RPM (0% = stopped, 100% = nominal). */
export interface RotorSpeedCommand {
  readonly mainPercentNr: number;
  /** Optional independent tail rotor %; defaults to mainPercentNr (mechanically gear-linked). */
  readonly tailPercentNr?: number;
}

/** Instantaneous rotor phase, angular velocities, and blur-disc visibility state. */
export interface RotorAnimationState {
  readonly mainAngleRad: number;
  readonly tailAngleRad: number;
  readonly mainUnwrappedRad: number;
  readonly tailUnwrappedRad: number;
  readonly mainRpm: number;
  readonly tailRpm: number;
  readonly mainOmegaRadPerSec: number;
  readonly tailOmegaRadPerSec: number;
  readonly mainBladesVisible: boolean;
  readonly mainBlurDiscVisible: boolean;
  readonly mainBlurOpacity: number;
  readonly tailBladesVisible: boolean;
  readonly tailBlurDiscVisible: boolean;
  readonly tailBlurOpacity: number;
}

const TWO_PI = Math.PI * 2;
const RPM_TO_RAD_PER_SEC = TWO_PI / 60;

/** Creates an initial stationary (0% Nr) rotor animation state. */
export function createInitialRotorState(): RotorAnimationState {
  return {
    mainAngleRad: 0,
    tailAngleRad: 0,
    mainUnwrappedRad: 0,
    tailUnwrappedRad: 0,
    mainRpm: 0,
    tailRpm: 0,
    mainOmegaRadPerSec: 0,
    tailOmegaRadPerSec: 0,
    mainBladesVisible: true,
    mainBlurDiscVisible: false,
    mainBlurOpacity: 0,
    tailBladesVisible: true,
    tailBlurDiscVisible: false,
    tailBlurOpacity: 0,
  };
}

/**
 * Advances main and tail rotor rotation by {@code dtSeconds} at the commanded percentage of
 * nominal RPM, smoothly switching to translucent blur discs at high speed to avoid the
 * stroboscopic wagon-wheel effect (Sub-Task 2.8.3).
 */
export function stepRotorAnimation(
  previous: RotorAnimationState,
  command: RotorSpeedCommand,
  dtSeconds: number,
  spec: RotorSpec = AW139_ROTOR_SPEC
): RotorAnimationState {
  const safeDt = Number.isFinite(dtSeconds) && dtSeconds > 0 ? dtSeconds : 0;
  const mainPct = clampPercent(command.mainPercentNr);
  const tailPct = clampPercent(command.tailPercentNr ?? mainPct);

  const mainRpm = (mainPct / 100) * spec.nominalMainRpm;
  const tailRpm = (tailPct / 100) * spec.nominalTailRpm;
  const mainOmega = mainRpm * RPM_TO_RAD_PER_SEC;
  const tailOmega = tailRpm * RPM_TO_RAD_PER_SEC;

  const mainUnwrapped = previous.mainUnwrappedRad + mainOmega * safeDt;
  const tailUnwrapped = previous.tailUnwrappedRad + tailOmega * safeDt;

  const mainBlur = computeBlurCrossfade(mainPct, spec);
  const tailBlur = computeBlurCrossfade(tailPct, spec);

  return {
    mainAngleRad: wrapRadians(mainUnwrapped),
    tailAngleRad: wrapRadians(tailUnwrapped),
    mainUnwrappedRad: mainUnwrapped,
    tailUnwrappedRad: tailUnwrapped,
    mainRpm,
    tailRpm,
    mainOmegaRadPerSec: mainOmega,
    tailOmegaRadPerSec: tailOmega,
    mainBladesVisible: mainBlur.bladesVisible,
    mainBlurDiscVisible: mainBlur.blurDiscVisible,
    mainBlurOpacity: mainBlur.blurOpacity,
    tailBladesVisible: tailBlur.bladesVisible,
    tailBlurDiscVisible: tailBlur.blurDiscVisible,
    tailBlurOpacity: tailBlur.blurOpacity,
  };
}

/** Applies computed rotor angles and blur-disc visibility directly to a loaded glTF helicopter rig. */
export function applyRotorStateToRig(
  rig: LoadedHelicopterRig,
  state: RotorAnimationState
): void {
  // Main rotor rotates around +Y; tail rotor rotates around +X.
  rig.mainRotorHub.rotation.y = state.mainAngleRad;
  rig.mainRotorBlades.visible = state.mainBladesVisible;
  rig.mainRotorBlurDisc.visible = state.mainBlurDiscVisible;
  setMeshOpacity(rig.mainRotorBlurDisc, state.mainBlurOpacity);

  rig.tailRotorHub.rotation.x = state.tailAngleRad;
  rig.tailRotorBlades.visible = state.tailBladesVisible;
  rig.tailRotorBlurDisc.visible = state.tailBlurDiscVisible;
  setMeshOpacity(rig.tailRotorBlurDisc, state.tailBlurOpacity);
}

function clampPercent(value: number): number {
  if (!Number.isFinite(value) || value <= 0) {
    return 0;
  }
  return Math.min(value, 130);
}

function wrapRadians(rad: number): number {
  const mod = rad % TWO_PI;
  return mod < 0 ? mod + TWO_PI : mod;
}

function computeBlurCrossfade(
  percentNr: number,
  spec: RotorSpec
): { bladesVisible: boolean; blurDiscVisible: boolean; blurOpacity: number } {
  if (percentNr < spec.blurFadeStartPercent) {
    return { bladesVisible: true, blurDiscVisible: false, blurOpacity: 0 };
  }
  if (percentNr >= spec.blurFullPercent) {
    return {
      bladesVisible: false,
      blurDiscVisible: true,
      blurOpacity: spec.maxBlurOpacity,
    };
  }
  const t =
    (percentNr - spec.blurFadeStartPercent) /
    Math.max(1e-6, spec.blurFullPercent - spec.blurFadeStartPercent);
  return {
    bladesVisible: true,
    blurDiscVisible: true,
    blurOpacity: t * spec.maxBlurOpacity,
  };
}

function setMeshOpacity(obj: THREE.Object3D, opacity: number): void {
  const mesh = obj as THREE.Mesh;
  if (mesh.material && !Array.isArray(mesh.material)) {
    const mat = mesh.material as THREE.MeshStandardMaterial;
    if (typeof mat.opacity === 'number') {
      mat.opacity = opacity;
    }
  }
}
