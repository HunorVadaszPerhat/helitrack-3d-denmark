package dk.helitrack.domain.surveillance;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * DO-260B / ED-102A ADS-B surveillance quality indicators carried with each track: Navigation
 * Integrity Category (NIC), Navigation Accuracy Category for Position (NACp), and Source Integrity
 * Level (SIL) (Sub-Task 3.2.2).
 *
 * <p>Safety invariant ("Done when"): a position without integrity data ({@code NIC} or {@code SIL}
 * missing or {@code 0}) is explicitly marked and {@link #canClearAlert()} returns {@code false}.
 */
public record SurveillanceQuality(
    OptionalInt nic,
    OptionalInt nacp,
    OptionalInt sil,
    IntegrityStatus integrityStatus) {

  public enum IntegrityStatus {
    /** Both NIC >= 1 and SIL >= 1 are present and verified. */
    VERIFIED,
    /** NIC == 0 or SIL == 0 (uncontained / degraded GNSS, e.g. interference). */
    LOW_INTEGRITY,
    /** NIC or SIL is absent from the surveillance source. */
    MISSING
  }

  public SurveillanceQuality {
    Objects.requireNonNull(nic, "nic must not be null");
    Objects.requireNonNull(nacp, "nacp must not be null");
    Objects.requireNonNull(sil, "sil must not be null");
    Objects.requireNonNull(integrityStatus, "integrityStatus must not be null");
    nic.ifPresent(v -> checkRange("NIC", v, 0, 11));
    nacp.ifPresent(v -> checkRange("NACp", v, 0, 11));
    sil.ifPresent(v -> checkRange("SIL", v, 0, 3));
  }

  /** Constructs a {@link SurveillanceQuality} and automatically derives its {@link IntegrityStatus}. */
  public static SurveillanceQuality of(Integer nic, Integer nacp, Integer sil) {
    OptionalInt nicOpt = nic == null ? OptionalInt.empty() : OptionalInt.of(nic);
    OptionalInt nacpOpt = nacp == null ? OptionalInt.empty() : OptionalInt.of(nacp);
    OptionalInt silOpt = sil == null ? OptionalInt.empty() : OptionalInt.of(sil);

    IntegrityStatus status;
    if (nicOpt.isEmpty() || silOpt.isEmpty()) {
      status = IntegrityStatus.MISSING;
    } else if (nicOpt.getAsInt() == 0 || silOpt.getAsInt() == 0) {
      status = IntegrityStatus.LOW_INTEGRITY;
    } else {
      status = IntegrityStatus.VERIFIED;
    }
    return new SurveillanceQuality(nicOpt, nacpOpt, silOpt, status);
  }

  /** Marks a position report that carries no integrity metadata at all. */
  public static SurveillanceQuality missing() {
    return of(null, null, null);
  }

  /**
   * Derives DO-260B NIC (0..11) from an Airborne Position Type Code (TC 9–18, 20–22) and NIC
   * Supplement-B bit.
   */
  public static int nicFromTypeCode(int typeCode, boolean nicSupplementB) {
    return switch (typeCode) {
      case 9, 20 -> 11; // Rc < 7.5 m
      case 10, 21 -> 10; // Rc < 25 m
      case 11 -> nicSupplementB ? 9 : 8; // Rc < 75 m (NIC 9) or < 0.1 NM (NIC 8)
      case 12 -> 7; // Rc < 0.2 NM
      case 13 -> 6; // Rc < 0.6 NM / 0.5 NM / 0.3 NM
      case 14 -> 5; // Rc < 1.0 NM
      case 15 -> 4; // Rc < 2.0 NM
      case 16 -> nicSupplementB ? 3 : 2; // Rc < 4 NM or < 8 NM
      case 17 -> 1; // Rc < 20 NM
      case 18, 22 -> 0; // Unknown / uncontained integrity
      default -> 0;
    };
  }

  /** Returns {@code true} iff this position carries verified integrity (NIC >= 1 and SIL >= 1). */
  public boolean hasIntegrityData() {
    return integrityStatus == IntegrityStatus.VERIFIED;
  }

  /**
   * Safety contract (Sub-Task 3.2.2): a position without verified integrity data MUST NOT clear an
   * active operational alert.
   */
  public boolean canClearAlert() {
    return hasIntegrityData();
  }

  /** Returns the DO-260B horizontal containment radius Rc bound in metres (NaN if unknown/NIC=0). */
  public double containmentRadiusMetres() {
    if (nic.isEmpty()) {
      return Double.NaN;
    }
    return switch (nic.getAsInt()) {
      case 11 -> 7.5;
      case 10 -> 25.0;
      case 9 -> 75.0;
      case 8 -> 185.2; // 0.1 NM
      case 7 -> 370.4; // 0.2 NM
      case 6 -> 1111.2; // 0.6 NM
      case 5 -> 1852.0; // 1.0 NM
      case 4 -> 3704.0; // 2.0 NM
      case 3 -> 7408.0; // 4.0 NM
      case 2 -> 14_816.0; // 8.0 NM
      case 1 -> 37_040.0; // 20.0 NM
      default -> Double.NaN; // NIC 0 = unknown
    };
  }

  /** Returns the DO-260B 95% Estimated Position Uncertainty (EPU) in metres (NaN if unknown/NACp=0). */
  public double epu95Metres() {
    if (nacp.isEmpty()) {
      return Double.NaN;
    }
    return switch (nacp.getAsInt()) {
      case 11 -> 3.0;
      case 10 -> 10.0;
      case 9 -> 30.0;
      case 8 -> 92.6; // 0.05 NM
      case 7 -> 185.2; // 0.1 NM
      case 6 -> 555.6; // 0.3 NM
      case 5 -> 926.0; // 0.5 NM
      case 4 -> 1852.0; // 1.0 NM
      case 3 -> 3704.0; // 2.0 NM
      case 2 -> 7408.0; // 4.0 NM
      case 1 -> 18_520.0; // 10.0 NM
      default -> Double.NaN;
    };
  }

  private static void checkRange(String name, int val, int min, int max) {
    if (val < min || val > max) {
      throw new IllegalArgumentException(
          name + " must be in [" + min + ", " + max + "], got " + val);
    }
  }
}
