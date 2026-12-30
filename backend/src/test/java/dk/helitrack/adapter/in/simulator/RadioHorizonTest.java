package dk.helitrack.adapter.in.simulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/**
 * Verifies the radio horizon rule used for coverage limits (Sub-Task 1.4.3): the roadmap's
 * "60 NM ring around Esbjerg for a helicopter at 1,500 ft" and the 8,900 ft needed to be seen at
 * Tyra East, 128 NM away.
 */
class RadioHorizonTest {

  @Test
  void coastalAntennaSeesHelicopterAt1500FeetOutToAboutSixtyNauticalMiles() {
    double rangeNm = RadioHorizon.lineOfSightNauticalMiles(100.0, 1_500.0);

    assertThat(rangeNm).isCloseTo(59.9, within(0.1));
  }

  @Test
  void seeingTyraEastFromEsbjergNeedsAbout8900Feet() {
    double altitudeFeet = RadioHorizon.minimumVisibleAltitudeFeet(100.0, 128.0);

    assertThat(altitudeFeet).isCloseTo(8_900.0, within(100.0));
  }

  @Test
  void minimumAltitudeAndRangeAreInverseOfEachOther() {
    double altitude = RadioHorizon.minimumVisibleAltitudeFeet(100.0, 90.0);

    assertThat(RadioHorizon.lineOfSightNauticalMiles(100.0, altitude))
        .isCloseTo(90.0, within(1e-9));
  }

  @Test
  void aircraftInsideTheAntennaHorizonIsVisibleAtAnyAltitude() {
    assertThat(RadioHorizon.minimumVisibleAltitudeFeet(100.0, 5.0)).isZero();
  }

  @Test
  void horizonOfAGroundPointIsZero() {
    assertThat(RadioHorizon.horizonNauticalMiles(0.0)).isZero();
    assertThat(RadioHorizon.horizonNauticalMiles(-50.0)).isZero();
  }
}
