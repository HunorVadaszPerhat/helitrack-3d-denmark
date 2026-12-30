package dk.helitrack.domain.surveillance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.surveillance.AlertClearanceIntegrityGuard.ClearanceDecision;
import dk.helitrack.domain.surveillance.AlertClearanceIntegrityGuard.ClearanceOutcome;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.AirbornePositionMessage;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.OperationalStatusMessage;
import dk.helitrack.domain.surveillance.SurveillanceQuality.IntegrityStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 3.2.2 (Quality indicators: NIC, NACp, SIL carried with each
 * track, and alert clearance integrity guard).
 *
 * <p>Done when: A position without integrity data is marked and cannot clear an alert.
 */
class SurveillanceQualityTest {

  private final Adsb1090EsDecoder decoder = new Adsb1090EsDecoder();

  @Test
  @DisplayName("3.2.2: decodes NIC from airborne position frame and NACp/SIL from TC 31 operational status frame")
  void decodesNicFromPositionAndNacpSilFromTc31() {
    // Golden TC 11 even frame (40621D) -> NIC = 8 (Rc < 0.1 NM = 185.2 m)
    AirbornePositionMessage pos =
        (AirbornePositionMessage) decoder.decodeHex("8D40621D58C382D690C8AC2863A7");
    assertThat(pos.typeCode()).isEqualTo(11);
    assertThat(pos.nic()).isEqualTo(8);

    // Build a valid CRC24 DF17 TC 31 (version=2, NIC-a=1, NACp=9, SIL=3, SIL-supp=1) frame
    byte[] payload11 = new byte[11];
    payload11[0] = (byte) 0x8D; // DF=17, CA=5
    payload11[1] = 0x45;
    payload11[2] = (byte) 0x81;
    payload11[3] = 0x01; // ICAO 458101
    payload11[4] = (byte) (31 << 3); // TC=31, subtype=0 (airborne)
    // frame[9]: version=2 (010), NIC-a=1, NACp=9 (1001) -> 0b0101_1001 = 0x59
    payload11[9] = (byte) 0x59;
    // frame[10]: GVA=2 (10), SIL=3 (11), NICbaro=1, HRD=0, SIL-supp=1, res=0 -> 0b1011_1010 = 0xBA
    payload11[10] = (byte) 0xBA;

    int parity = ModeSCrc.computeParityForPayload(payload11);
    byte[] frame14 = new byte[14];
    System.arraycopy(payload11, 0, frame14, 0, 11);
    frame14[11] = (byte) ((parity >>> 16) & 0xFF);
    frame14[12] = (byte) ((parity >>> 8) & 0xFF);
    frame14[13] = (byte) (parity & 0xFF);

    OperationalStatusMessage op = (OperationalStatusMessage) decoder.decode(frame14);
    assertThat(op.icao24()).isEqualTo("458101");
    assertThat(op.adsbVersion()).isEqualTo(2);
    assertThat(op.nicSupplementA()).isTrue();
    assertThat(op.nacp()).isEqualTo(9);
    assertThat(op.sil()).isEqualTo(3);
    assertThat(op.silPerSample()).isTrue();

    SurveillanceQuality q = SurveillanceQuality.of(pos.nic(), op.nacp(), op.sil());
    assertThat(q.integrityStatus()).isEqualTo(IntegrityStatus.VERIFIED);
    assertThat(q.hasIntegrityData()).isTrue();
    assertThat(q.canClearAlert()).isTrue();
    assertThat(q.containmentRadiusMetres()).isCloseTo(185.2, within(0.01));
    assertThat(q.epu95Metres()).isCloseTo(30.0, within(0.01));
  }

  @Test
  @DisplayName("3.2.2 Done-when: a position without integrity data is marked and cannot clear an alert")
  void positionWithoutIntegrityDataIsMarkedAndCannotClearAlert() {
    // Case 1: Completely missing integrity metadata (e.g. legacy feed with no NIC/SIL)
    SurveillanceQuality missing = SurveillanceQuality.missing();
    assertThat(missing.integrityStatus()).isEqualTo(IntegrityStatus.MISSING);
    assertThat(missing.hasIntegrityData()).isFalse();
    assertThat(missing.canClearAlert()).isFalse();

    ClearanceDecision dMissing = AlertClearanceIntegrityGuard.evaluate(true, missing);
    assertThat(dMissing.outcome()).isEqualTo(ClearanceOutcome.BLOCKED_NO_INTEGRITY);
    assertThat(dMissing.alertCleared()).isFalse();
    assertThat(dMissing.integrityStatus()).isEqualTo(IntegrityStatus.MISSING);

    // Case 2: GNSS interference near Bornholm (Scenario S5) drops NIC=0 (TC 18)
    int degradedNic = SurveillanceQuality.nicFromTypeCode(18, false);
    assertThat(degradedNic).isEqualTo(0);
    SurveillanceQuality zeroNic = SurveillanceQuality.of(degradedNic, 0, 3);
    assertThat(zeroNic.integrityStatus()).isEqualTo(IntegrityStatus.LOW_INTEGRITY);
    assertThat(zeroNic.canClearAlert()).isFalse();

    ClearanceDecision dZeroNic = AlertClearanceIntegrityGuard.evaluate(true, zeroNic);
    assertThat(dZeroNic.outcome()).isEqualTo(ClearanceOutcome.BLOCKED_NO_INTEGRITY);
    assertThat(dZeroNic.alertCleared()).isFalse();

    // Case 3: SIL=0 (unverified source integrity)
    SurveillanceQuality zeroSil = SurveillanceQuality.of(8, 9, 0);
    assertThat(zeroSil.integrityStatus()).isEqualTo(IntegrityStatus.LOW_INTEGRITY);
    assertThat(AlertClearanceIntegrityGuard.evaluate(true, zeroSil).alertCleared()).isFalse();

    // Case 4: Verified integrity (NIC=8, NACp=9, SIL=3) ALLOWS clearing when geometrically clear
    SurveillanceQuality verified = SurveillanceQuality.of(8, 9, 3);
    ClearanceDecision dVerified = AlertClearanceIntegrityGuard.evaluate(true, verified);
    assertThat(dVerified.outcome()).isEqualTo(ClearanceOutcome.ALLOW_CLEAR);
    assertThat(dVerified.alertCleared()).isTrue();
    assertThat(dVerified.integrityStatus()).isEqualTo(IntegrityStatus.VERIFIED);

    // Case 5: Verified integrity does NOT clear if still geometrically inside alerting volume
    ClearanceDecision dNotClear = AlertClearanceIntegrityGuard.evaluate(false, verified);
    assertThat(dNotClear.outcome()).isEqualTo(ClearanceOutcome.KEEP_ACTIVE);
    assertThat(dNotClear.alertCleared()).isFalse();
  }
}
