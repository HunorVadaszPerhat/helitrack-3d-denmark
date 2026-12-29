package dk.helitrack.domain.model;

/**
 * Surveillance position quality indicators that travel with every {@link PositionReport}.
 *
 * <p>ADS-B integrity fields ({@code nic}, {@code nacP}, {@code sil}) may be {@code null} when a
 * source such as the OpenSky REST feed does not expose them; whenever present they are strictly
 * range-validated against ICAO Annex 10 / DO-260B limits.
 */
public record ReportQuality(Integer nic, Integer nacP, Integer sil, boolean onGround) {

  public static final int MAX_NIC = 11;
  public static final int MAX_NACP = 11;
  public static final int MAX_SIL = 3;

  public ReportQuality {
    if (nic != null && (nic < 0 || nic > MAX_NIC)) {
      throw new DomainValidationException(
          RejectionCause.INVALID_QUALITY, "NIC out of range [0, 11]: " + nic);
    }
    if (nacP != null && (nacP < 0 || nacP > MAX_NACP)) {
      throw new DomainValidationException(
          RejectionCause.INVALID_QUALITY, "NACp out of range [0, 11]: " + nacP);
    }
    if (sil != null && (sil < 0 || sil > MAX_SIL)) {
      throw new DomainValidationException(
          RejectionCause.INVALID_QUALITY, "SIL out of range [0, 3]: " + sil);
    }
  }

  public static ReportQuality of(Integer nic, Integer nacP, Integer sil, boolean onGround) {
    return new ReportQuality(nic, nacP, sil, onGround);
  }

  public static ReportQuality unknown(boolean onGround) {
    return new ReportQuality(null, null, null, onGround);
  }

  public boolean hasIntegrityMetrics() {
    return nic != null || nacP != null || sil != null;
  }
}
