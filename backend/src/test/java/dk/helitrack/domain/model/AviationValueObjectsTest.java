package dk.helitrack.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Requirements-based normal and robustness unit tests for Sub-Task 1.2.2 value objects.
 *
 * <p>Traces to HT-DOM-01 (out-of-range rejection with typed cause) and HT-DOM-02 (unit and vertical
 * reference stored on every altitude; no bare numeric altitude APIs).
 */
class AviationValueObjectsTest {

  @Nested
  @Tag("HT-DOM-01")
  @DisplayName("Icao24 (24-bit ICAO aircraft address)")
  class Icao24Tests {

    @Test
    void acceptsAndCanonicalizesDanishAllocation() {
      Icao24 address = Icao24.of(" 4581a2 ");

      assertThat(address.hex()).isEqualTo("4581A2");
      assertThat(address.intValue()).isEqualTo(0x4581A2);
      assertThat(address.isDanishAllocation()).isTrue();
    }

    @Test
    void distinguishesNonDanishAllocations() {
      assertThat(Icao24.of("458000").isDanishAllocation()).isTrue();
      assertThat(Icao24.of("45FFFF").isDanishAllocation()).isTrue();
      assertThat(Icao24.of("457FFF").isDanishAllocation()).isFalse();
      assertThat(Icao24.of("460000").isDanishAllocation()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ZZZZZZ", "000000", "FFFFFF", "4581A", "4581A20", "45 1A2", "", "   "})
    void rejectsOutOfRangeOrMalformedAddresses(String raw) {
      assertThatThrownBy(() -> Icao24.of(raw))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_ICAO24);
    }

    @Test
    void rejectsNullAddress() {
      assertThatThrownBy(() -> Icao24.of(null))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_ICAO24);
    }
  }

  @Nested
  @Tag("HT-DOM-01")
  @DisplayName("Callsign (ICAO Mode S flight identification)")
  class CallsignTests {

    @Test
    void trimsModeSPaddingAndNormalizesUppercase() {
      Callsign callsign = Callsign.of("  oyhtk1  ");

      assertThat(callsign.value()).isEqualTo("OYHTK1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "TOOLONG12", "OY-HTK", "OY HTK", "RESQ@1"})
    void rejectsInvalidCallsigns(String raw) {
      assertThatThrownBy(() -> Callsign.of(raw))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_CALLSIGN);
    }

    @Test
    void rejectsNullCallsign() {
      assertThatThrownBy(() -> Callsign.of(null))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_CALLSIGN);
    }
  }

  @Nested
  @Tag("HT-DOM-01")
  @DisplayName("Squawk (12-bit octal Mode A transponder code)")
  class SquawkTests {

    @Test
    void acceptsValidOctalCodesAndIdentifiesEmergencySquawks() {
      assertThat(Squawk.of("7000").isSpecialEmergencyCode()).isFalse();
      assertThat(Squawk.of("0000").code()).isEqualTo("0000");
      assertThat(Squawk.of("7777").code()).isEqualTo("7777");

      assertThat(Squawk.of("7500").isHijack()).isTrue();
      assertThat(Squawk.of("7500").isSpecialEmergencyCode()).isTrue();
      assertThat(Squawk.of("7600").isRadioFailure()).isTrue();
      assertThat(Squawk.of("7600").isSpecialEmergencyCode()).isTrue();
      assertThat(Squawk.of("7700").isEmergency()).isTrue();
      assertThat(Squawk.of("7700").isSpecialEmergencyCode()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"7800", "7778", "9000", "123", "12345", "ABCD", "-100", ""})
    void rejectsNonOctalOrMalformedSquawks(String raw) {
      assertThatThrownBy(() -> Squawk.of(raw))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_SQUAWK);
    }

    @Test
    void rejectsNullSquawk() {
      assertThatThrownBy(() -> Squawk.of(null))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_SQUAWK);
    }
  }

  @Nested
  @Tag("HT-DOM-02")
  @DisplayName("PressureAltitude and GeometricAltitude (unit- and datum-safe)")
  class AltitudeTests {

    @Test
    void pressureAltitudeStoresUnitAndStandardPressureReference() {
      PressureAltitude alt = PressureAltitude.of(1_500.0, AltitudeUnit.FEET);

      assertThat(alt.value()).isEqualTo(1_500.0);
      assertThat(alt.unit()).isEqualTo(AltitudeUnit.FEET);
      assertThat(alt.reference()).isEqualTo(AltitudeReference.STANDARD_PRESSURE_1013_25_HPA);
      assertThat(alt.inFeet()).isCloseTo(1_500.0, within(1e-9));
      assertThat(alt.inMetres()).isCloseTo(457.2, within(1e-9));
      assertThat(alt.toUnit(AltitudeUnit.METRES).unit()).isEqualTo(AltitudeUnit.METRES);
      assertThat(alt.toUnit(AltitudeUnit.METRES).inFeet()).isCloseTo(1_500.0, within(1e-9));
    }

    @Test
    void geometricAltitudeStoresUnitAndGeometricReference() {
      GeometricAltitude ellipsoid = GeometricAltitude.aboveEllipsoid(298.3992, AltitudeUnit.METRES);
      GeometricAltitude msl = GeometricAltitude.aboveMeanSeaLevel(859.0, AltitudeUnit.FEET);
      GeometricAltitude agl = GeometricAltitude.aboveGroundLevel(713.0, AltitudeUnit.FEET);

      assertThat(ellipsoid.reference()).isEqualTo(AltitudeReference.WGS84_ELLIPSOID);
      assertThat(ellipsoid.unit()).isEqualTo(AltitudeUnit.METRES);
      assertThat(ellipsoid.inFeet()).isCloseTo(979.0, within(1e-4));

      assertThat(msl.reference()).isEqualTo(AltitudeReference.MEAN_SEA_LEVEL);
      assertThat(agl.reference()).isEqualTo(AltitudeReference.GROUND_LEVEL);
    }

    @Test
    void geometricAltitudeRejectsStandardPressureReference() {
      assertThatThrownBy(
              () ->
                  GeometricAltitude.of(
                      1_500.0, AltitudeUnit.FEET, AltitudeReference.STANDARD_PRESSURE_1013_25_HPA))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_ALTITUDE_REFERENCE);
    }

    @Test
    void rejectsOutOfRangeNonFiniteOrNullUnitAltitudes() {
      assertThatThrownBy(() -> PressureAltitude.of(-1_001.0, AltitudeUnit.FEET))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_ALTITUDE);

      assertThatThrownBy(() -> PressureAltitude.of(126_751.0, AltitudeUnit.FEET))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_ALTITUDE);

      assertThatThrownBy(() -> PressureAltitude.of(Double.NaN, AltitudeUnit.FEET))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_ALTITUDE);

      assertThatThrownBy(() -> PressureAltitude.of(1_000.0, null))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_ALTITUDE);

      assertThatThrownBy(() -> GeometricAltitude.aboveEllipsoid(Double.POSITIVE_INFINITY, AltitudeUnit.METRES))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_ALTITUDE);

      assertThatThrownBy(() -> GeometricAltitude.of(500.0, AltitudeUnit.FEET, null))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_ALTITUDE_REFERENCE);
    }

    @Test
    void noPublicMethodOrConstructorTakesBareNumberForAltitude() {
      List<Class<?>> altitudeTypes =
          List.of(Altitude.class, PressureAltitude.class, GeometricAltitude.class);

      for (Class<?> type : altitudeTypes) {
        for (Constructor<?> ctor : type.getConstructors()) {
          assertNumericParametersPairedWithAltitudeUnit(ctor.getName(), ctor.getParameterTypes());
        }
        for (Method method : type.getDeclaredMethods()) {
          if (!Modifier.isPublic(method.getModifiers()) || method.isSynthetic()) {
            continue;
          }
          assertNumericParametersPairedWithAltitudeUnit(
              type.getSimpleName() + "#" + method.getName(), method.getParameterTypes());
        }
      }
    }

    private void assertNumericParametersPairedWithAltitudeUnit(
        String signature, Class<?>[] parameterTypes) {
      boolean hasNumericParam =
          Arrays.stream(parameterTypes).anyMatch(this::isBareNumericType);
      if (hasNumericParam) {
        boolean hasAltitudeUnitParam =
            Arrays.stream(parameterTypes).anyMatch(AltitudeUnit.class::equals);
        assertThat(hasAltitudeUnitParam)
            .as("Public altitude API %s must not accept a bare number without AltitudeUnit", signature)
            .isTrue();
      }
    }

    private boolean isBareNumericType(Class<?> type) {
      return type == double.class
          || type == float.class
          || type == int.class
          || type == long.class
          || Number.class.isAssignableFrom(type);
    }
  }

  @Test
  @DisplayName("VerticalRate converts units and rejects impossible values (3.4.3)")
  void verticalRate() {
    assertThat(VerticalRate.ofFeetPerMinute(-1_000).metresPerSecond()).isCloseTo(-5.08, within(1e-9));
    assertThat(VerticalRate.ofMetresPerSecond(5.08).inFeetPerMinute()).isCloseTo(1_000, within(1e-9));
    for (double wrong : new double[] {Double.NaN, Double.POSITIVE_INFINITY, 32_641, -32_641}) {
      assertThatThrownBy(() -> VerticalRate.ofFeetPerMinute(wrong))
          .isInstanceOf(DomainValidationException.class);
    }
  }

  @Nested
  @Tag("HT-DOM-01")
  @DisplayName("GroundSpeed (unit-safe horizontal speed)")
  class GroundSpeedTests {

    @Test
    void convertsAccuratelyBetweenKnotsMetresPerSecondAndKmPerHour() {
      GroundSpeed cruise = GroundSpeed.of(120.0, SpeedUnit.KNOTS);
      GroundSpeed hover = GroundSpeed.of(0.0, SpeedUnit.KNOTS);

      assertThat(cruise.inKnots()).isCloseTo(120.0, within(1e-9));
      assertThat(cruise.inMetresPerSecond()).isCloseTo(61.7333333333, within(1e-6));
      assertThat(cruise.inKilometresPerHour()).isCloseTo(222.24, within(1e-9));
      assertThat(cruise.toUnit(SpeedUnit.METRES_PER_SECOND).inKnots())
          .isCloseTo(120.0, within(1e-9));
      assertThat(hover.inKnots()).isZero();
    }

    @ParameterizedTest
    @ValueSource(doubles = {-0.1, -50.0, 1_000.1, Double.NaN, Double.POSITIVE_INFINITY})
    void rejectsOutOfRangeOrNonFiniteSpeeds(double knots) {
      assertThatThrownBy(() -> GroundSpeed.of(knots, SpeedUnit.KNOTS))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_GROUND_SPEED);
    }

    @Test
    void rejectsNullUnit() {
      assertThatThrownBy(() -> GroundSpeed.of(100.0, null))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_GROUND_SPEED);
    }
  }

  @Nested
  @Tag("HT-DOM-01")
  @DisplayName("TrueTrack (degrees clockwise from True North)")
  class TrueTrackTests {

    @Test
    void acceptsValidRangeAndComputesShortestAngularDifference() {
      assertThat(TrueTrack.ofDegrees(0.0).inDegrees()).isEqualTo(0.0);
      assertThat(TrueTrack.ofDegrees(-0.0)).isEqualTo(TrueTrack.ofDegrees(0.0));
      assertThat(TrueTrack.ofDegrees(90.0).inRadians()).isCloseTo(Math.PI / 2.0, within(1e-12));
      assertThat(TrueTrack.ofDegrees(359.999).inDegrees()).isEqualTo(359.999);

      TrueTrack northWest = TrueTrack.ofDegrees(350.0);
      TrueTrack northEast = TrueTrack.ofDegrees(10.0);
      assertThat(northWest.angularDifferenceDegrees(northEast)).isCloseTo(20.0, within(1e-9));
      assertThat(northEast.angularDifferenceDegrees(northWest)).isCloseTo(-20.0, within(1e-9));
    }

    @ParameterizedTest
    @ValueSource(doubles = {361.0, 360.0, -0.001, -1.0, Double.NaN, Double.NEGATIVE_INFINITY})
    void rejectsOutOfRangeOrNonFiniteTracks(double degrees) {
      assertThatThrownBy(() -> TrueTrack.ofDegrees(degrees))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_TRUE_TRACK);
    }
  }
}
