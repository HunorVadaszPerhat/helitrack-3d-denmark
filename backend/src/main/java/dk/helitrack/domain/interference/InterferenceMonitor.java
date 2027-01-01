package dk.helitrack.domain.interference;

import dk.helitrack.domain.interference.InterferenceArea.Suspicion;
import dk.helitrack.domain.interference.NavigationWatch.Sign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.SurveillanceSource;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Finds places where the satellite navigation of several aircraft is disturbed at the same time
 * (Sub-Task 3.3.4).
 *
 * <p>One aircraft with bad values has a fault. Two or more in the same place probably have the same
 * cause outside the aircraft, and that is what makes a grid cell suspicious. Neighbouring cells are
 * counted together, because two aircraft close to each other may still be in different cells.
 *
 * <p>Live and simulated aircraft never support each other (Design Rule 6). Not thread-safe.
 */
public final class InterferenceMonitor {

  static final int MIN_AIRCRAFT = 2;

  /** In busy airspace two faults at the same time are no surprise, so the share counts as well. */
  static final double MIN_SHARE = 0.2;

  /** How recent a report or a sign must be to count. */
  static final Duration RECENT = Duration.ofSeconds(60);

  /** A flag stays this long after the last sign, because interference comes and goes. */
  public static final Duration CLEAR_AFTER = Duration.ofMinutes(5);

  private static final Duration FORGET_AIRCRAFT_AFTER = Duration.ofMinutes(5);

  private record AircraftKey(Icao24 icao24, SurveillanceSource source) {}

  private record AreaKey(DataProvenance provenance, GridCell cell) {}

  private static final class Aircraft {
    private final NavigationWatch watch = new NavigationWatch();
    private Instant newestReport;
    private Instant seenAt;
  }

  /** An aircraft in the last minute, as all its sensors together see it. */
  private record Recent(Icao24 icao24, DataProvenance provenance, GridCell cell, Sign sign) {}

  private final Map<AircraftKey, Aircraft> aircraft = new HashMap<>();
  private final Map<AreaKey, InterferenceArea> areas = new HashMap<>();

  /**
   * Takes one report into account. The same report may be passed again; only new ones count.
   *
   * @param now the time here. Times inside the report are only compared with each other, because
   *     a simulation may run faster than real time.
   */
  public void observe(PositionReport report, Instant now) {
    if (report.quality().onGround()) {
      return; // Buildings block satellites, and other integrity rules apply.
    }
    Aircraft entry =
        aircraft.computeIfAbsent(
            new AircraftKey(report.icao24(), report.source()), key -> new Aircraft());
    if (entry.newestReport == null || report.timeOfApplicability().isAfter(entry.newestReport)) {
      entry.watch.accept(report);
      entry.newestReport = report.timeOfApplicability();
      entry.seenAt = now;
    }
  }

  /** Flags and clears cells, and returns all that are flagged now, in a stable order. */
  public List<InterferenceArea> evaluate(Instant now) {
    aircraft.values().removeIf(entry -> isOlderThan(entry.seenAt, now, FORGET_AIRCRAFT_AFTER));

    Collection<Recent> recent = recentAircraft(now);
    recent.stream()
        .filter(seen -> seen.sign != Sign.NONE)
        .map(seen -> new AreaKey(seen.provenance, seen.cell))
        .distinct()
        .forEach(key -> evaluate(key, recent, now));

    areas.values().removeIf(area -> isOlderThan(area.lastSignAt(), now, CLEAR_AFTER));
    return areas.values().stream()
        .sorted(
            Comparator.comparing(InterferenceArea::provenance)
                .thenComparing(area -> area.cell().row())
                .thenComparing(area -> area.cell().column()))
        .toList();
  }

  private void evaluate(AreaKey key, Collection<Recent> recent, Instant now) {
    Map<Sign, Long> count =
        recent.stream()
            .filter(seen -> seen.provenance == key.provenance && seen.cell.isNextTo(key.cell))
            .collect(Collectors.groupingBy(Recent::sign, Collectors.counting()));
    int drops = count.getOrDefault(Sign.INTEGRITY_DROP, 0L).intValue();
    int jumps = count.getOrDefault(Sign.POSITION_JUMP, 0L).intValue();
    long all = drops + jumps + count.getOrDefault(Sign.NONE, 0L);
    if (drops + jumps < MIN_AIRCRAFT || drops + jumps < MIN_SHARE * all) {
      return;
    }

    InterferenceArea before = areas.get(key);
    // Spoofers often jam first. Once seen, the more dangerous of the two stays until it is over.
    boolean spoofing =
        jumps >= MIN_AIRCRAFT || before != null && before.suspicion() == Suspicion.SPOOFING;
    areas.put(
        key,
        new InterferenceArea(
            key.provenance,
            key.cell,
            spoofing ? Suspicion.SPOOFING : Suspicion.JAMMING,
            drops,
            jumps,
            before == null ? now : before.since(),
            now));
  }

  /** One entry per aircraft, even if several sensors hear it: the one with the worst sign. */
  private Collection<Recent> recentAircraft(Instant now) {
    Map<String, Recent> recent = new HashMap<>();
    aircraft.forEach(
        (key, entry) -> {
          if (!isOlderThan(entry.seenAt, now, RECENT)) {
            DataProvenance provenance = key.source.provenance();
            recent.merge(
                provenance + key.icao24.hex(),
                new Recent(
                    key.icao24,
                    provenance,
                    GridCell.of(entry.watch.trustedPosition()),
                    entry.watch.sign()),
                (a, b) -> a.sign.compareTo(b.sign) >= 0 ? a : b);
          }
        });
    return recent.values();
  }

  private static boolean isOlderThan(Instant then, Instant now, Duration limit) {
    return Duration.between(then, now).compareTo(limit) > 0;
  }
}
