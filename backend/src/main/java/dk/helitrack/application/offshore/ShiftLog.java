package dk.helitrack.application.offshore;

import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.Handover;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.SearchConditions;
import dk.helitrack.domain.offshore.ShiftNote;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Port to everything that was recorded about offshore flights, as one log (Sub-Task 3.5.6). */
public interface ShiftLog {

  /**
   * @param recordedAt when it was written into the log, by the clock of the database. It decides to
   *     which handover the entry belongs
   */
  record Logged<T>(T entry, Instant recordedAt) {}

  record LastSeen(Wgs84Position position, Instant at) {}

  /**
   * @param lastSeen null if the service had no position when the phase was recorded
   */
  record LoggedPhase(PhaseStart start, LastSeen lastSeen) {}

  record LoggedSearch(UUID flightId, SearchConditions conditions) {}

  /**
   * The log up to a time.
   *
   * @param flights every version of each flight, in order, for the flights that were open at the end
   *     or that the period says something about
   * @param phases and the next two, of the same flights, also from before the period
   * @param notes of the period only
   * @param positions of the active flights at a handover; empty for a shift that is still running
   */
  record Records(
      List<Logged<OffshoreFlight>> flights,
      List<Logged<LoggedPhase>> phases,
      List<Logged<PhaseAcknowledged>> acknowledged,
      List<Logged<LoggedSearch>> searches,
      List<Logged<ShiftNote>> notes,
      Map<UUID, LastSeen> positions) {}

  /**
   * Reads the period after {@code from}, up to and including {@code until}.
   *
   * @param handover its number, or null for a shift that is still running
   */
  Records read(Instant from, Instant until, Integer handover);

  void append(ShiftNote note);

  /**
   * Ends the shift. Everything that was recorded before belongs to this handover, and everything
   * after it to the next one.
   *
   * @param number one more than the last handover
   * @return empty if this number exists already, so somebody else was faster
   */
  Optional<Handover> handOver(int number, String by, String to, String remarks);

  /** Newest first. */
  List<Handover> newestHandovers(int limit);

  Optional<Handover> findHandover(int number);
}
