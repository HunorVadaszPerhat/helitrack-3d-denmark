package dk.helitrack.domain.altimetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.model.AltitudeReference;
import org.junit.jupiter.api.Test;

/**
 * Verifies Sub-Task 2.4.4 ("Sample a coarse terrain grid under each track, and treat water as sea
 * level. Done when: A helicopter parked at Roskilde reads 0 ft, within 15 ft.").
 */
class CoarseDanishTerrainServiceTest {

  private final CoarseDanishTerrainService terrainService = new CoarseDanishTerrainService();

  @Test
  void helicopterParkedAtRoskildeReadsZeroFeetAglWithin15Feet() {
    // Roskilde EKRK official AIP elevation: 146 ft (44.5 m) MSL.
    HeightAboveGround parked = terrainService.heightAboveGround(146.0, 55.5856, 12.1314);
    assertThat(parked.reference()).isEqualTo(AltitudeReference.GROUND_LEVEL);
    assertThat(parked.surfaceType()).isEqualTo(SurfaceType.LAND);
    assertThat(parked.heightAglFeet()).isCloseTo(0.0, within(15.0));
    assertThat(parked.onGround()).isTrue();

    // Roadmap 4-altitude check at Roskilde: 859 ft MSL -> 713 ft above Roskilde aerodrome.
    HeightAboveGround airborne = terrainService.heightAboveGround(859.0, 55.5856, 12.1314);
    assertThat(airborne.heightAglFeet()).isCloseTo(713.0, within(15.0));
    assertThat(airborne.onGround()).isFalse();

    // Also verify Esbjerg (97 ft MSL) and Billund (247 ft MSL).
    assertThat(terrainService.heightAboveGround(97.0, 55.5259, 8.5534).heightAglFeet())
        .isCloseTo(0.0, within(15.0));
    assertThat(terrainService.heightAboveGround(247.0, 55.7403, 9.1518).heightAglFeet())
        .isCloseTo(0.0, within(15.0));
  }

  @Test
  void treatsNorthSeaAndKattegatWaterStrictlyAsSeaLevel() {
    // Tyra East offshore helideck (North Sea) -> water at 0 ft MSL.
    HeightAboveGround tyra = terrainService.heightAboveGround(500.0, 55.7192, 4.7964);
    assertThat(tyra.surfaceType()).isEqualTo(SurfaceType.WATER);
    assertThat(tyra.terrainElevationFeetMsl()).isEqualTo(0.0);
    assertThat(tyra.heightAglFeet()).isEqualTo(500.0);
    assertThat(tyra.onGround()).isFalse();

    // Horns Rev offshore wind farm (55.53° N, 7.90° E) -> water at 0 ft MSL.
    TerrainElevation hornsRev = terrainService.elevationAt(55.53, 7.90);
    assertThat(hornsRev.surfaceType()).isEqualTo(SurfaceType.WATER);
    assertThat(hornsRev.elevationMetresMsl()).isEqualTo(0.0);

    // Kattegat open sea (56.60° N, 11.40° E) -> water at 0 ft MSL.
    TerrainElevation kattegat = terrainService.elevationAt(56.60, 11.40);
    assertThat(kattegat.surfaceType()).isEqualTo(SurfaceType.WATER);
    assertThat(kattegat.elevationFeetMsl()).isEqualTo(0.0);
  }
}
