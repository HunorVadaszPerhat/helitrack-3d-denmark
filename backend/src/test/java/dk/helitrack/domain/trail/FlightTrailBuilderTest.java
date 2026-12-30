package dk.helitrack.domain.trail;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.Icao24;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Pure domain tests for {@link FlightTrailBuilder} (Sub-Task 2.2.2, {@code HT-TRL-02}):
 * verifies time ordering, strict splitting on a 5-minute dropout, configurable gap limits, and
 * omission of isolated single-point observations.
 */
class FlightTrailBuilderTest {

  private static final Icao24 HELI = Icao24.of("458801");

  @Test
  @Tag("HT-TRL-02")
  @DisplayName("HT-TRL-02: A 5-minute dropout produces two separate segments, never bridging the gap")
  void fiveMinuteDropoutSplitsIntoTwoSegments() {
    Instant t0 = Instant.parse("2026-12-30T08:00:00Z");
    List<TrailVertex> input = new ArrayList<>();

    // Leg 1: 6 points every 10 s (08:00:00 .. 08:00:50).
    for (int i = 0; i < 6; i++) {
      input.add(new TrailVertex(8.55 - i * 0.01, 55.52 + i * 0.002, 450.0 + i * 5.0, t0.plusSeconds(i * 10L)));
    }
    // 5-minute surveillance dropout (300 s > default 120 s maxGap).
    Instant leg2Start = t0.plusSeconds(50).plus(Duration.ofMinutes(5));
    // Leg 2: 5 points every 10 s (08:05:50 .. 08:06:30).
    for (int i = 0; i < 5; i++) {
      input.add(
          new TrailVertex(
              7.20 - i * 0.01, 55.65 + i * 0.002, 480.0 - i * 5.0, leg2Start.plusSeconds(i * 10L)));
    }

    // Shuffle input to prove builder always orders strictly by time before building LineStringZ.
    Collections.shuffle(input, new Random(42L));

    List<TrailSegment> segments =
        FlightTrailBuilder.buildSegments(
            HELI,
            "simulator-coast-ekeb",
            AltitudeReference.WGS84_ELLIPSOID,
            input,
            FlightTrailBuilder.DEFAULT_MAX_GAP);

    assertThat(segments).hasSize(2);

    TrailSegment seg1 = segments.get(0);
    TrailSegment seg2 = segments.get(1);

    assertThat(seg1.pointCount()).isEqualTo(6);
    assertThat(seg1.startedAt()).isEqualTo(t0);
    assertThat(seg1.endedAt()).isEqualTo(t0.plusSeconds(50));

    assertThat(seg2.pointCount()).isEqualTo(5);
    assertThat(seg2.startedAt()).isEqualTo(leg2Start);
    assertThat(seg2.endedAt()).isEqualTo(leg2Start.plusSeconds(40));

    assertThat(Duration.between(seg1.endedAt(), seg2.startedAt())).isEqualTo(Duration.ofMinutes(5));
  }

  @Test
  @Tag("HT-TRL-02")
  @DisplayName("Configurable maxGap splits at maxGap + 1 ms and keeps maxGap connected")
  void respectsConfigurableMaxGapBoundaryAndDropsIsolatedSinglePoint() {
    Instant t0 = Instant.parse("2026-12-30T09:00:00Z");
    Duration maxGap = Duration.ofSeconds(30);

    List<TrailVertex> points =
        List.of(
            new TrailVertex(8.55, 55.52, 300.0, t0),
            // Exactly 30 s gap -> stays connected in segment 1.
            new TrailVertex(8.54, 55.52, 310.0, t0.plusSeconds(30)),
            // 30.001 s gap -> splits; this isolated single point is followed by another 60 s gap so it cannot form a LineStringZ.
            new TrailVertex(8.50, 55.52, 320.0, t0.plusSeconds(60).plusMillis(1)),
            // 60 s later: two points 10 s apart -> segment 2.
            new TrailVertex(8.40, 55.52, 330.0, t0.plusSeconds(120).plusMillis(1)),
            new TrailVertex(8.39, 55.52, 340.0, t0.plusSeconds(130).plusMillis(1)));

    List<TrailSegment> segments =
        FlightTrailBuilder.buildSegments(
            HELI, "sim-gap-boundary", AltitudeReference.MEAN_SEA_LEVEL, points, maxGap);

    assertThat(segments).hasSize(2);
    assertThat(segments.get(0).pointCount()).isEqualTo(2);
    assertThat(segments.get(1).pointCount()).isEqualTo(2);
  }
}
