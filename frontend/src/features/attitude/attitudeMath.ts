import * as THREE from 'three';

/** Vector in aerospace North-East-Down (NED) local tangent coordinates. */
export interface NedVector {
  readonly north: number;
  readonly east: number;
  readonly down: number;
}

/**
 * Aerospace Euler attitude angles in degrees (intrinsic Z-Y-X / Yaw -> Pitch -> Roll):
 * - {@code yawDegrees}: heading clockwise from true North ({@code 0° = N, 090° = E, 180° = S, 270° = W}).
 * - {@code pitchDegrees}: nose elevation above horizon ({@code +10°} raises the nose).
 * - {@code rollDegrees}: bank angle ({@code +20°} lowers the right/starboard side).
 */
export interface EulerAttitudeDegrees {
  readonly yawDegrees: number;
  readonly pitchDegrees: number;
  readonly rollDegrees: number;
}

const DEG_TO_RAD = Math.PI / 180;
const RAD_TO_DEG = 180 / Math.PI;

/**
 * Right-handed world basis vectors in glTF 2.0 / Three.js Y-up coordinates matching aerospace NED:
 *   North (+N) = +Z (0, 0, +1)
 *   East  (+E) = -X (-1, 0, 0)
 *   Down  (+D) = -Y (0, -1, 0)   ->   Up (-D) = +Y (0, +1, 0)
 *
 * Right-handedness check: North x East = (0, 0, +1) x (-1, 0, 0) = (0, -1, 0) = Down.
 */
export const GLTF_NORTH = new THREE.Vector3(0, 0, 1);
export const GLTF_EAST = new THREE.Vector3(-1, 0, 0);
export const GLTF_UP = new THREE.Vector3(0, 1, 0);
export const GLTF_DOWN = new THREE.Vector3(0, -1, 0);

/** Body-frame unit vectors of helitrack-aw139.glb at neutral (yaw=0, pitch=0, roll=0). */
export const BODY_NOSE = new THREE.Vector3(0, 0, 1);
export const BODY_RIGHT_STARBOARD = new THREE.Vector3(-1, 0, 0);
export const BODY_LEFT_PORT = new THREE.Vector3(1, 0, 0);
export const BODY_TOP = new THREE.Vector3(0, 1, 0);

/** Maps an aerospace NED vector (North, East, Down) into glTF Y-up coordinates (-East, -Down, North). */
export function nedToGltf(ned: NedVector): THREE.Vector3 {
  return new THREE.Vector3(-ned.east, -ned.down, ned.north);
}

/** Maps a glTF Y-up vector back into aerospace NED (North, East, Down). */
export function gltfToNed(vec: THREE.Vector3): NedVector {
  return {
    north: vec.z,
    east: -vec.x,
    down: -vec.y,
  };
}

/**
 * Builds a unit glTF Y-up {@link THREE.Quaternion} from aerospace intrinsic Yaw -> Pitch -> Roll
 * degrees (Sub-Task 2.8.2):
 * - Yaw (+psi): clockwise from North = rotation by -psi around +Y (equivalently +psi around Down).
 * - Pitch (+theta): nose up = rotation by -theta around +X (equivalently +theta around Right/-X).
 * - Roll (+phi): right side down = rotation by +phi around +Z (Forward/Nose).
 *
 * Composition: {@code q = qYaw * qPitch * qRoll}, avoiding Euler gimbal lock.
 */
export function attitudeToGltfQuaternion(attitude: EulerAttitudeDegrees): THREE.Quaternion {
  const yawRad = attitude.yawDegrees * DEG_TO_RAD;
  const pitchRad = attitude.pitchDegrees * DEG_TO_RAD;
  const rollRad = attitude.rollDegrees * DEG_TO_RAD;

  const qYaw = new THREE.Quaternion().setFromAxisAngle(GLTF_UP, -yawRad);
  const qPitch = new THREE.Quaternion().setFromAxisAngle(BODY_LEFT_PORT, -pitchRad);
  const qRoll = new THREE.Quaternion().setFromAxisAngle(BODY_NOSE, rollRad);

  return qYaw.multiply(qPitch).multiply(qRoll).normalize();
}

/**
 * Extracts aerospace {@link EulerAttitudeDegrees} (yaw in [0, 360), pitch in [-90, 90], roll in
 * [-180, 180]) from a glTF Y-up unit quaternion.
 */
export function quaternionToAttitudeDegrees(q: THREE.Quaternion): EulerAttitudeDegrees {
  const normalized = q.clone().normalize();
  const nose = BODY_NOSE.clone().applyQuaternion(normalized);
  const right = BODY_RIGHT_STARBOARD.clone().applyQuaternion(normalized);
  const top = BODY_TOP.clone().applyQuaternion(normalized);

  const noseNed = gltfToNed(nose);
  const rightNed = gltfToNed(right);
  const topNed = gltfToNed(top);

  // Pitch: asin(-noseNed.down) = asin(nose.y)
  const sinPitch = Math.max(-1, Math.min(1, -noseNed.down));
  const pitchRad = Math.asin(sinPitch);

  // Yaw: atan2(noseNed.east, noseNed.north)
  let yawDeg = Math.atan2(noseNed.east, noseNed.north) * RAD_TO_DEG;
  if (yawDeg < 0) {
    yawDeg += 360;
  }

  // Roll: atan2(rightNed.down, topNed.down * -1) = atan2(-right.y, top.y)
  const rollRad = Math.atan2(rightNed.down, -topNed.down);

  return {
    yawDegrees: yawDeg % 360,
    pitchDegrees: pitchRad * RAD_TO_DEG,
    rollDegrees: rollRad * RAD_TO_DEG,
  };
}

/** Spherical linear interpolation between two attitude quaternions (gimbal-lock free). */
export function slerpAttitude(
  from: THREE.Quaternion,
  to: THREE.Quaternion,
  alpha: number
): THREE.Quaternion {
  const clamped = Math.max(0, Math.min(1, alpha));
  return from.clone().slerp(to, clamped).normalize();
}
