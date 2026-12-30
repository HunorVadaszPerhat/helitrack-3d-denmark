package dk.helitrack.domain.obstacle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for Sub-Task 2.6.1 (Danish Energy Agency turbine register import, 0.1 m unknown
 * sentinel handling, EPSG:25832 projection, and exact row accounting).
 */
class DeaTurbineRegisterParserTest {

  private static final LocalDate REGISTER_DATE = LocalDate.of(2026, 5, 15);
  private static final String SOURCE = "Danish Energy Agency (Energistyrelsen)";

  @Test
  @DisplayName("UTM Zone 32N (EPSG:25832) round-trips WGS-84 coordinates across Denmark within 1 mm")
  void utm32RoundTripsAcrossDenmark() {
    double[][] testPoints = {
      {55.4900, 7.8400}, // Horns Rev 1 (North Sea)
      {56.6000, 11.2100}, // Anholt (Kattegat)
      {55.0200, 12.9300}, // Kriegers Flak (Baltic)
      {55.6180, 12.6560}, // Kastrup
    };

    for (double[] pt : testPoints) {
      Utm32Projection.Utm32Point utm = Utm32Projection.wgs84ToUtm32(pt[0], pt[1]);
      Utm32Projection.Wgs84Point back =
          Utm32Projection.utm32ToWgs84(utm.eastingMetres(), utm.northingMetres());
      assertThat(back.latitudeDegrees()).isCloseTo(pt[0], within(1e-7));
      assertThat(back.longitudeDegrees()).isCloseTo(pt[1], within(1e-7));
    }
  }

  @Test
  @DisplayName(
      "2.6.1: loaded + rejected equals total rows; 0.1 m DEA sentinel is treated as missing")
  void accountsForEveryRowAndTreatsPointOneMetreAsMissing() {
    String csv =
        """
        gsrn_id;wind_farm;offshore;utm32_easting_m;utm32_northing_m;hub_height_m;rotor_diameter_m;foundation_top_m
        570715000000001001;Horns Rev 1;hav;426520;6150120;70,0;80,0;9,5
        570715000000005002;Thor;hav;421900;6247000;138,0;236,0;0,1
        570715000000009001;Horns Rev 3;hav;419000;6172540;0,1;164,0;14,0
        570715000000009002;Anholt;hav;636400;6274500;81,6;0,1;12,2
        570715000000009003;Thor;hav;;;138,0;236,0;16,5
        570715000000001001;Horns Rev 1;hav;426520;6150120;70,0;80,0;9,5
        ;MissingIdFarm;hav;426520;6150120;70,0;80,0;9,5
        """;

    TurbineImportReport report = DeaTurbineRegisterParser.parseCsv(csv, SOURCE, REGISTER_DATE);

    assertThat(report.totalRows()).isEqualTo(7);
    assertThat(report.loaded()).hasSize(2);
    assertThat(report.rejected()).hasSize(5);
    assertThat(report.loaded().size() + report.rejected().size()).isEqualTo(report.totalRows());

    // Valid turbine with known foundation height.
    WindTurbine hornsRev = report.loaded().get(0);
    assertThat(hornsRev.gsrnId()).isEqualTo("570715000000001001");
    assertThat(hornsRev.hubHeightMetres()).isEqualTo(70.0);
    assertThat(hornsRev.rotorDiameterMetres()).isEqualTo(80.0);
    assertThat(hornsRev.foundationTopMetres()).isEqualTo(9.5);
    assertThat(hornsRev.latitude()).isBetween(55.4, 55.6);
    assertThat(hornsRev.longitude()).isBetween(7.7, 8.0);

    // Valid turbine whose foundation height is DEA's 0.1 m sentinel -> null (never 0.0).
    WindTurbine thorMissingFoundation = report.loaded().get(1);
    assertThat(thorMissingFoundation.gsrnId()).isEqualTo("570715000000005002");
    assertThat(thorMissingFoundation.foundationTopMetres()).isNull();

    // Every rejected row carries an explicit non-blank reason.
    assertThat(report.rejected())
        .allSatisfy(r -> assertThat(r.reason()).isNotBlank());
    assertThat(report.rejected().get(0).reason()).contains("0.1 m sentinel");
    assertThat(report.rejected().get(1).reason()).contains("0.1 m sentinel");
    assertThat(report.rejected().get(2).reason()).contains("coordinates");
    assertThat(report.rejected().get(3).reason()).contains("Duplicate GSRN");
    assertThat(report.rejected().get(4).reason()).contains("Missing GSRN");
  }
}
