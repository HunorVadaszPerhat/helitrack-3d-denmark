package dk.helitrack.domain.altimetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/**
 * Verifies Sub-Task 2.4.3 ("The Danish DVR90 grid covers 7° to 17° E. West of that, at Tyra for
 * example, fall back to EGM2008. Done when: Roskilde returns 36.63 m and Esbjerg 40.76 m, each
 * within 2 cm. The answer names the model used.").
 */
class DanishGeoidServiceTest {

  private final DanishGeoidService geoidService = new DanishGeoidService();

  @Test
  void returnsRoskildeAndEsbjergWithin2CmUsingDvr90() {
    // Roskilde EKRK: 55.5856° N, 12.1314° E -> 36.63 m ± 0.02 m (DVR90)
    GeoidUndulation roskilde = geoidService.undulationAt(55.5856, 12.1314);
    assertThat(roskilde.model()).isEqualTo(GeoidModelId.DVR90);
    assertThat(roskilde.modelDescription()).contains("DVR90");
    assertThat(roskilde.undulationMetres()).isCloseTo(36.63, within(0.02));

    // Roadmap 4-altitude check at Roskilde: 859 ft MSL + 36.63 m (120.18 ft) = ~979 ft WGS-84 ellipsoid.
    assertThat(roskilde.mslFeetToEllipsoidFeet(859.0)).isCloseTo(979.0, within(1.0));

    // Esbjerg EKEB: 55.5259° N, 8.5534° E -> 40.76 m ± 0.02 m (DVR90)
    GeoidUndulation esbjerg = geoidService.undulationAt(55.5259, 8.5534);
    assertThat(esbjerg.model()).isEqualTo(GeoidModelId.DVR90);
    assertThat(esbjerg.modelDescription()).contains("DVR90");
    assertThat(esbjerg.undulationMetres()).isCloseTo(40.76, within(0.02));

    // Round-trip MSL <-> ellipsoid conversion.
    double ellipsoidM = esbjerg.mslToEllipsoidMetres(261.8);
    assertThat(esbjerg.ellipsoidToMslMetres(ellipsoidM)).isCloseTo(261.8, within(1e-9));
  }

  @Test
  void fallsBackToEgm2008WestOf7DegreesEastAtTyraEast() {
    // Tyra East offshore helideck: 55.7192° N, 4.7964° E (west of 7° E DVR90 boundary).
    GeoidUndulation tyraEast = geoidService.undulationAt(55.7192, 4.7964);
    assertThat(tyraEast.model()).isEqualTo(GeoidModelId.EGM2008);
    assertThat(tyraEast.modelDescription()).contains("EGM2008");
    assertThat(tyraEast.undulationMetres()).isBetween(42.0, 46.0);

    // Just inside 7° E boundary uses DVR90; just west of 7° E falls back to EGM2008.
    assertThat(geoidService.undulationAt(55.6, 7.01).model()).isEqualTo(GeoidModelId.DVR90);
    assertThat(geoidService.undulationAt(55.6, 6.99).model()).isEqualTo(GeoidModelId.EGM2008);
  }
}
