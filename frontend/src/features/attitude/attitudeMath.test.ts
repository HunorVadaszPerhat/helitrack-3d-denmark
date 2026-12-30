import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import {
  attitudeToGltfQuaternion,
  BODY_LEFT_PORT,
  BODY_NOSE,
  BODY_RIGHT_STARBOARD,
  BODY_TOP,
  GLTF_DOWN,
  GLTF_EAST,
  GLTF_NORTH,
  gltfToNed,
  nedToGltf,
  quaternionToAttitudeDegrees,
  slerpAttitude,
} from './attitudeMath';

describe('Attitude mathematics — NED to glTF Y-up quaternions (Sub-Task 2.8.2)', () => {
  it('preserves right-handedness when mapping NED (North, East, Down) to glTF (Y-up)', () => {
    const north = nedToGltf({ north: 1, east: 0, down: 0 });
    const east = nedToGltf({ north: 0, east: 1, down: 0 });
    const down = nedToGltf({ north: 0, east: 0, down: 1 });

    expect(north.distanceTo(GLTF_NORTH)).toBeCloseTo(0, 9);
    expect(east.distanceTo(GLTF_EAST)).toBeCloseTo(0, 9);
    expect(down.distanceTo(GLTF_DOWN)).toBeCloseTo(0, 9);

    // North x East === Down in a right-handed frame.
    const cross = new THREE.Vector3().crossVectors(north, east);
    expect(cross.distanceTo(down)).toBeCloseTo(0, 9);

    // Round-trip arbitrary NED vector.
    const sample = { north: 12.5, east: -4.25, down: 3.1 };
    const back = gltfToNed(nedToGltf(sample));
    expect(back.north).toBeCloseTo(sample.north, 9);
    expect(back.east).toBeCloseTo(sample.east, 9);
    expect(back.down).toBeCloseTo(sample.down, 9);
  });

  it('satisfies the Sub-Task 2.8.2 attitude test table: pitch +10° raises nose, roll +20° lowers right side, yaw 090° points east', () => {
    // 1. Pitch +10° raises the nose (+Y > 0).
    const qPitch = attitudeToGltfQuaternion({ yawDegrees: 0, pitchDegrees: 10, rollDegrees: 0 });
    const nosePitched = BODY_NOSE.clone().applyQuaternion(qPitch);
    expect(nosePitched.y).toBeCloseTo(Math.sin((10 * Math.PI) / 180), 6);
    expect(nosePitched.y).toBeGreaterThan(0);
    expect(nosePitched.z).toBeCloseTo(Math.cos((10 * Math.PI) / 180), 6);
    expect(nosePitched.x).toBeCloseTo(0, 6);

    // 2. Roll +20° lowers the right (starboard) side (-Y < 0) and raises the left (port) side (+Y > 0).
    const qRoll = attitudeToGltfQuaternion({ yawDegrees: 0, pitchDegrees: 0, rollDegrees: 20 });
    const rightRolled = BODY_RIGHT_STARBOARD.clone().applyQuaternion(qRoll);
    const leftRolled = BODY_LEFT_PORT.clone().applyQuaternion(qRoll);
    expect(rightRolled.y).toBeCloseTo(-Math.sin((20 * Math.PI) / 180), 6);
    expect(rightRolled.y).toBeLessThan(0);
    expect(leftRolled.y).toBeCloseTo(Math.sin((20 * Math.PI) / 180), 6);
    expect(leftRolled.y).toBeGreaterThan(0);

    // 3. Yaw 090° points the nose due East (glTF -X, NED east = +1).
    const qYawEast = attitudeToGltfQuaternion({ yawDegrees: 90, pitchDegrees: 0, rollDegrees: 0 });
    const noseEast = BODY_NOSE.clone().applyQuaternion(qYawEast);
    const noseEastNed = gltfToNed(noseEast);
    expect(noseEast.distanceTo(GLTF_EAST)).toBeCloseTo(0, 6);
    expect(noseEastNed.east).toBeCloseTo(1, 6);
    expect(noseEastNed.north).toBeCloseTo(0, 6);
    expect(noseEastNed.down).toBeCloseTo(0, 6);

    // 4. Combined attitude (yaw 090°, pitch +10°, roll +20°):
    //    nose points East & up; right side lowers; unit quaternion round-trips cleanly.
    const combined = { yawDegrees: 90, pitchDegrees: 10, rollDegrees: 20 };
    const qCombined = attitudeToGltfQuaternion(combined);
    expect(qCombined.length()).toBeCloseTo(1, 9);

    const noseCombined = BODY_NOSE.clone().applyQuaternion(qCombined);
    const rightCombined = BODY_RIGHT_STARBOARD.clone().applyQuaternion(qCombined);
    const topCombined = BODY_TOP.clone().applyQuaternion(qCombined);
    expect(noseCombined.x).toBeLessThan(0); // pointing East (-X)
    expect(noseCombined.y).toBeGreaterThan(0); // nose raised (+Y)
    expect(rightCombined.y).toBeLessThan(0); // right wing lowered (-Y)
    expect(topCombined.y).toBeGreaterThan(0); // upright

    const extracted = quaternionToAttitudeDegrees(qCombined);
    expect(extracted.yawDegrees).toBeCloseTo(90, 5);
    expect(extracted.pitchDegrees).toBeCloseTo(10, 5);
    expect(extracted.rollDegrees).toBeCloseTo(20, 5);
  });

  it('interpolates smoothly via slerp without gimbal lock across 350° -> 010° north wrap', () => {
    const qFrom = attitudeToGltfQuaternion({ yawDegrees: 350, pitchDegrees: 0, rollDegrees: 0 });
    const qTo = attitudeToGltfQuaternion({ yawDegrees: 10, pitchDegrees: 0, rollDegrees: 0 });
    const qMid = slerpAttitude(qFrom, qTo, 0.5);
    const mid = quaternionToAttitudeDegrees(qMid);
    // Midpoint between 350° and 010° must be due North (0° / 360°), NOT 180° South.
    const distFromNorth = Math.min(mid.yawDegrees, 360 - mid.yawDegrees);
    expect(distFromNorth).toBeCloseTo(0, 4);
  });
});
