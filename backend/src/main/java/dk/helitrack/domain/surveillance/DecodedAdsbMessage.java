package dk.helitrack.domain.surveillance;

/**
 * Sealed hierarchy of decoded 1090 MHz Extended Squitter (DF=17) ADS-B messages (Sub-Task 3.2.1).
 */
public sealed interface DecodedAdsbMessage
    permits DecodedAdsbMessage.IdentificationMessage,
        DecodedAdsbMessage.AirbornePositionMessage,
        DecodedAdsbMessage.AirborneVelocityMessage,
        DecodedAdsbMessage.OperationalStatusMessage,
        DecodedAdsbMessage.UnsupportedTypeCodeMessage {

  String icao24();

  int typeCode();

  /** TC 1..4: Aircraft identification and emitter category. */
  record IdentificationMessage(
      String icao24, int typeCode, int emitterCategory, String callsign)
      implements DecodedAdsbMessage {}

  /** TC 9..18 (barometric altitude) or TC 20..22 (GNSS altitude): Airborne position (CPR) + NIC. */
  record AirbornePositionMessage(
      String icao24,
      int typeCode,
      int surveillanceStatus,
      int nic,
      int altitudeFeet,
      boolean barometricAltitude,
      boolean oddFlag,
      int cprLatRaw,
      int cprLonRaw)
      implements DecodedAdsbMessage {}

  /**
   * TC 19: Airborne velocity (ground speed for subtypes 1-2; airspeed/heading for subtypes 3-4).
   * The vertical rate is null if the aircraft does not state it.
   */
  record AirborneVelocityMessage(
      String icao24,
      int typeCode,
      int subtype,
      double speedKnots,
      double trackOrHeadingDeg,
      boolean isAirspeedHeading,
      Integer verticalRateFpm,
      boolean verticalRateBarometric)
      implements DecodedAdsbMessage {}

  /** TC 31: Aircraft operational status carrying ADS-B version, NIC-a, NACp, and SIL (Sub-Task 3.2.2). */
  record OperationalStatusMessage(
      String icao24,
      int typeCode,
      int subtype,
      int adsbVersion,
      boolean nicSupplementA,
      int nacp,
      int sil,
      boolean silPerSample)
      implements DecodedAdsbMessage {}

  /** Any valid DF17 frame whose Type Code is outside the decoded operational subset. */
  record UnsupportedTypeCodeMessage(String icao24, int typeCode) implements DecodedAdsbMessage {}
}
