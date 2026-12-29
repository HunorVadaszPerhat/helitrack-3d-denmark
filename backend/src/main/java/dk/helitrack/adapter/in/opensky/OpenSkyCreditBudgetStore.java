package dk.helitrack.adapter.in.opensky;

import java.util.Optional;

/**
 * Persistence contract for storing OpenSky daily credit usage and 429 pause deadlines across
 * process restarts (HT-ING-01).
 */
public interface OpenSkyCreditBudgetStore {

  /** Loads the most recently persisted budget snapshot, if present and readable. */
  Optional<CreditBudgetSnapshot> load();

  /** Persists the latest budget snapshot durably. */
  void save(CreditBudgetSnapshot snapshot);
}
