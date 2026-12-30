package dk.helitrack.domain.airspace;

import java.util.Objects;

/**
 * Evaluates an aircraft's vertical position against an airspace volume's lower and upper limits in
 * the exact {@link VerticalDatum} in which each limit was published (Sub-Task 2.5.3; {@code
 * HT-AIR-02}).
 */
public final class VerticalLimitEvaluator {

  private static final double FEET_PER_FLIGHT_LEVEL = 100.0;

  private VerticalLimitEvaluator() {}

  /**
   * Compares {@code state} against {@code lowerLimit} and {@code upperLimit}, each in its own
   * published datum. Boundary values ({@code == lower} or {@code == upper}) are treated as {@link
   * VerticalRelation#INSIDE}.
   */
  public static VerticalRelation evaluate(
      AircraftVerticalState state, VerticalLimit lowerLimit, VerticalLimit upperLimit) {
    Objects.requireNonNull(state, "state must not be null");
    Objects.requireNonNull(lowerLimit, "lowerLimit must not be null");
    Objects.requireNonNull(upperLimit, "upperLimit must not be null");

    if (isBelowLimit(state, lowerLimit)) {
      return VerticalRelation.BELOW;
    }
    if (isAboveLimit(state, upperLimit)) {
      return VerticalRelation.ABOVE;
    }
    return VerticalRelation.INSIDE;
  }

  private static boolean isBelowLimit(AircraftVerticalState state, VerticalLimit lower) {
    return switch (lower.datum()) {
      case SFC -> state.heightAglFeet() < 0.0;
      case AGL -> state.heightAglFeet() < lower.value();
      case AMSL -> state.altitudeMslFeet() < lower.value();
      case FL -> state.pressureAltitudeFeet() < lower.value() * FEET_PER_FLIGHT_LEVEL;
      case UNL -> false;
    };
  }

  private static boolean isAboveLimit(AircraftVerticalState state, VerticalLimit upper) {
    return switch (upper.datum()) {
      case UNL -> false;
      case SFC -> state.heightAglFeet() > 0.0;
      case AGL -> state.heightAglFeet() > upper.value();
      case AMSL -> state.altitudeMslFeet() > upper.value();
      case FL -> state.pressureAltitudeFeet() > upper.value() * FEET_PER_FLIGHT_LEVEL;
    };
  }
}
