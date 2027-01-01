package dk.helitrack.domain.airpicture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.obstacle.Utm32Projection;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GridNorthTest {

  @ParameterizedTest(name = "{0}")
  @CsvSource({"Tyra East, 55.72, 4.80", "Billund, 55.74, 9.15", "Roenne, 55.06, 14.76"})
  void matchesTheProjection(String name, double latitude, double longitude) {
    Utm32Projection.Utm32Point here = Utm32Projection.wgs84ToUtm32(latitude, longitude);
    Utm32Projection.Utm32Point north = Utm32Projection.wgs84ToUtm32(latitude + 0.001, longitude);
    double gridBearingOfTrueNorth =
        Math.toDegrees(
            Math.atan2(
                north.eastingMetres() - here.eastingMetres(),
                north.northingMetres() - here.northingMetres()));

    assertThat(GridNorth.convergenceDegrees(latitude, longitude))
        .isCloseTo(-gridBearingOfTrueNorth, within(0.01));
  }
}
