package dk.helitrack.domain.obstacle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for Sub-Task 2.6.2 (Obstacle geometry: tip height = foundation top + hub height +
 * rotor radius; three hand-checked turbines match; missing foundation height is flagged and never
 * taken as zero).
 */
class TurbineObstacleGeometryTest {

  private static final String SOURCE = "Danish Energy Agency (Energistyrelsen)";
  private static final LocalDate DATE = LocalDate.of(2026, 5, 15);

  @Test
  @DisplayName(
      "2.6.2: three hand-checked Danish offshore turbines match exact tip height (foundation + hub + radius)")
  void threeHandCheckedTurbinesMatchExactTipHeight() {
    // 1. Horns Rev 1: foundation 9.5 m + hub 70.0 m + rotor radius 40.0 m (80 m / 2) = 119.5 m MSL.
    WindTurbine hornsRev1 =
        new WindTurbine(
            "570715000000001001",
            "Horns Rev 1",
            true,
            55.4900,
            7.8400,
            426520.0,
            6150120.0,
            70.0,
            80.0,
            9.5,
            SOURCE,
            DATE);
    TurbineObstacleGeometry g1 = TurbineObstacleGeometry.from(hornsRev1);
    assertThat(g1.quality()).isEqualTo(ObstacleGeometryQuality.COMPLETE);
    assertThat(g1.foundationHeightMissing()).isFalse();
    assertThat(g1.warningFlag()).isNull();
    assertThat(g1.rotorRadiusMetres()).isCloseTo(40.0, within(1e-9));
    assertThat(g1.hubHeightMslMetres()).isCloseTo(79.5, within(1e-9));
    assertThat(g1.tipHeightMslMetres()).isCloseTo(119.5, within(1e-9));
    assertThat(g1.tipHeightMslFeet()).isCloseTo(119.5 / 0.3048, within(1e-6));
    assertThat(g1.lowerSweptBladeMslMetres()).isCloseTo(39.5, within(1e-9));

    // 2. Horns Rev 3: foundation 14.0 m + hub 105.0 m + rotor radius 82.0 m (164 m / 2) = 201.0 m MSL.
    WindTurbine hornsRev3 =
        new WindTurbine(
            "570715000000003001",
            "Horns Rev 3",
            true,
            55.6900,
            7.6800,
            417100.0,
            6172540.0,
            105.0,
            164.0,
            14.0,
            SOURCE,
            DATE);
    TurbineObstacleGeometry g2 = TurbineObstacleGeometry.from(hornsRev3);
    assertThat(g2.quality()).isEqualTo(ObstacleGeometryQuality.COMPLETE);
    assertThat(g2.foundationHeightMissing()).isFalse();
    assertThat(g2.rotorRadiusMetres()).isCloseTo(82.0, within(1e-9));
    assertThat(g2.hubHeightMslMetres()).isCloseTo(119.0, within(1e-9));
    assertThat(g2.tipHeightMslMetres()).isCloseTo(201.0, within(1e-9));
    assertThat(g2.tipHeightMslFeet()).isCloseTo(201.0 / 0.3048, within(1e-6));
    assertThat(g2.lowerSweptBladeMslMetres()).isCloseTo(37.0, within(1e-9));

    // 3. Thor (May 2026): foundation 16.5 m + hub 138.0 m + rotor radius 118.0 m (236 m / 2) = 272.5 m MSL.
    WindTurbine thor =
        new WindTurbine(
            "570715000000005001",
            "Thor",
            true,
            56.3600,
            7.7200,
            420800.0,
            6247000.0,
            138.0,
            236.0,
            16.5,
            SOURCE,
            DATE);
    TurbineObstacleGeometry g3 = TurbineObstacleGeometry.from(thor);
    assertThat(g3.quality()).isEqualTo(ObstacleGeometryQuality.COMPLETE);
    assertThat(g3.foundationHeightMissing()).isFalse();
    assertThat(g3.rotorRadiusMetres()).isCloseTo(118.0, within(1e-9));
    assertThat(g3.hubHeightMslMetres()).isCloseTo(154.5, within(1e-9));
    assertThat(g3.tipHeightMslMetres()).isCloseTo(272.5, within(1e-9));
    assertThat(g3.tipHeightMslFeet()).isCloseTo(272.5 / 0.3048, within(1e-6));
    assertThat(g3.lowerSweptBladeMslMetres()).isCloseTo(36.5, within(1e-9));
  }

  @Test
  @DisplayName("2.6.2: missing foundation height is explicitly flagged and never taken as zero")
  void missingFoundationHeightIsFlaggedAndNeverAssumedZero() {
    WindTurbine thorMissingFoundation =
        new WindTurbine(
            "570715000000005002",
            "Thor",
            true,
            56.3600,
            7.7400,
            421900.0,
            6247000.0,
            138.0,
            236.0,
            null,
            SOURCE,
            DATE);

    TurbineObstacleGeometry geom = TurbineObstacleGeometry.from(thorMissingFoundation);

    assertThat(geom.foundationHeightMissing()).isTrue();
    assertThat(geom.quality()).isEqualTo(ObstacleGeometryQuality.MISSING_FOUNDATION_HEIGHT);
    assertThat(geom.warningFlag()).isNotBlank().contains("never assumed zero");
    // Exact MSL tip height MUST be null (never 0.0 + 138.0 + 118.0 = 256.0 m disguised as MSL).
    assertThat(geom.tipHeightMslMetres()).isNull();
    assertThat(geom.tipHeightMslFeet()).isNull();
    assertThat(geom.hubHeightMslMetres()).isNull();
    assertThat(geom.lowerSweptBladeMslMetres()).isNull();
    // Above-foundation geometry is still available for engineering visibility.
    assertThat(geom.rotorRadiusMetres()).isCloseTo(118.0, within(1e-9));
    assertThat(geom.tipHeightAboveFoundationMetres()).isCloseTo(256.0, within(1e-9));
  }
}
