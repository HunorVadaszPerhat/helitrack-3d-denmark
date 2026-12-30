package dk.helitrack.domain.trail;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.trail.TrailSimplifier.ErrorAnalysis;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Analysis and verification tests for Sub-Task 2.2.3 ({@code HT-TRL-03}):
 *
 * <ul>
 *   <li>Hover-climb scenario over Horns Rev keeps its highest and lowest points within 50 ft (where
 *       2D-only {@code ST_Simplify} would erase the vertical climb).
 *   <li>Full offshore cruise + climb + turn + descent leg stays strictly within 50 m horizontally
 *       and 50 ft vertically of all stored positions while achieving high vertex reduction.
 * </ul>
 */
class TrailSimplifierTest {

  private static final Logger log = LoggerFactory.getLogger(TrailSimplifierTest.class);
  private static final Icao24 HELI = Icao24.of("458805");

  @Test
  @Tag("HT-TRL-03")
  @DisplayName(
      "HT-TRL-03: Hover-climb scenario keeps highest (1,500 ft) and lowest (150 ft) points within 50 ft")
  void hoverClimbKeepsHighestAndLowestPointsWithinFiftyFeet() {
    Instant t0 = Instant.parse("2026-12-30T10:00:00Z");
    double lat = 55.4850;
    double lon = 7.8400; // Horns Rev offshore wind farm

    // Helicopter hovers at fixed (lat, lon): climbs 150 ft -> 1,500 ft over 60 s, then descends to 180 ft over 60 s.
    List<TrailVertex> vertices = new ArrayList<>();
    for (int i = 0; i <= 60; i++) {
      double altFt = 150.0 + (1_350.0 * (i / 60.0));
      vertices.add(new TrailVertex(lon, lat, altFt * TrailSimplifier.METRES_PER_FOOT, t0.plusSeconds(i)));
    }
    for (int i = 1; i <= 60; i++) {
      double altFt = 1_500.0 - (1_320.0 * (i / 60.0));
      vertices.add(
          new TrailVertex(lon, lat, altFt * TrailSimplifier.METRES_PER_FOOT, t0.plusSeconds(60 + i)));
    }

    TrailSegment original =
        new TrailSegment(
            HELI,
            "sim-horns-rev-hover",
            AltitudeReference.MEAN_SEA_LEVEL,
            vertices.getFirst().timestamp(),
            vertices.getLast().timestamp(),
            vertices);

    TrailSegment simplified = TrailSimplifier.simplify(original);
    ErrorAnalysis analysis = TrailSimplifier.analyze(original, simplified);

    log.info(
        "HT-TRL-03 hover-climb: {} -> {} vertices (compression={}%), maxH={} m, maxV={} ft, highErr={} ft, lowErr={} ft",
        analysis.originalVertexCount(),
        analysis.simplifiedVertexCount(),
        Math.round(analysis.compressionRatio() * 100),
        String.format("%.2f", analysis.maxHorizontalErrorMetres()),
        String.format("%.2f", analysis.maxVerticalErrorFeet()),
        String.format("%.2f", analysis.highestPointErrorFeet()),
        String.format("%.2f", analysis.lowestPointErrorFeet()));

    // Must keep the 1,500 ft apex (at least 3 vertices: start, apex, end) and stay within 50 ft.
    assertThat(simplified.pointCount()).isGreaterThanOrEqualTo(3);
    assertThat(simplified.pointCount()).isLessThan(10);
    assertThat(analysis.highestPointErrorFeet()).isLessThanOrEqualTo(50.0);
    assertThat(analysis.lowestPointErrorFeet()).isLessThanOrEqualTo(50.0);
    assertThat(analysis.maxVerticalErrorFeet()).isLessThanOrEqualTo(50.0);
    assertThat(analysis.maxHorizontalErrorMetres()).isLessThanOrEqualTo(50.0);
  }

  @Test
  @Tag("HT-TRL-03")
  @DisplayName(
      "HT-TRL-03: 1,000-point Esbjerg-Tyra leg stays within 50 m horizontally and 50 ft vertically with >80% reduction")
  void offshoreFlightLegStaysWithinFiftyMetresAndFiftyFeet() {
    Instant t0 = Instant.parse("2026-12-30T11:00:00Z");
    List<TrailVertex> vertices = new ArrayList<>(1_000);

    for (int i = 0; i < 1_000; i++) {
      double progress = i / 999.0;
      // Gentle curved route westward across the North Sea.
      double lon = 8.55 - 3.8 * progress;
      double lat = 55.52 + 0.18 * Math.sin(Math.PI * progress);

      // Realistic vertical profile: climb 100 -> 1,500 ft, cruise with gentle thermal, descend to 120 ft.
      double altFt;
      if (progress < 0.15) {
        altFt = 100.0 + 1_400.0 * (progress / 0.15);
      } else if (progress < 0.85) {
        altFt = 1_500.0 + 80.0 * Math.sin(4.0 * Math.PI * (progress - 0.15) / 0.70);
      } else {
        altFt = 1_500.0 - 1_380.0 * ((progress - 0.85) / 0.15);
      }

      vertices.add(
          new TrailVertex(lon, lat, altFt * TrailSimplifier.METRES_PER_FOOT, t0.plusSeconds(i * 2L)));
    }

    TrailSegment original =
        new TrailSegment(
            HELI,
            "sim-esbjerg-tyra",
            AltitudeReference.WGS84_ELLIPSOID,
            vertices.getFirst().timestamp(),
            vertices.getLast().timestamp(),
            vertices);

    TrailSegment simplified = TrailSimplifier.simplify(original);
    ErrorAnalysis analysis = TrailSimplifier.analyze(original, simplified);

    log.info(
        "HT-TRL-03 offshore leg: {} -> {} vertices (compression={}%), maxH={} m, maxV={} ft",
        analysis.originalVertexCount(),
        analysis.simplifiedVertexCount(),
        Math.round(analysis.compressionRatio() * 100),
        String.format("%.2f", analysis.maxHorizontalErrorMetres()),
        String.format("%.2f", analysis.maxVerticalErrorFeet()));

    assertThat(analysis.compressionRatio()).isGreaterThan(0.80);
    assertThat(analysis.maxHorizontalErrorMetres()).isLessThanOrEqualTo(50.0);
    assertThat(analysis.maxVerticalErrorFeet()).isLessThanOrEqualTo(50.0);
    assertThat(analysis.highestPointErrorFeet()).isLessThanOrEqualTo(50.0);
    assertThat(analysis.lowestPointErrorFeet()).isLessThanOrEqualTo(50.0);
  }
}
