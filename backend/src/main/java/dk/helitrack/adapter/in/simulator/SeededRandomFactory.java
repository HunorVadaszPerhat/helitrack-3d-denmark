package dk.helitrack.adapter.in.simulator;

import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;

/**
 * Factory for deterministic, seeded pseudo-random number generators used by the simulator
 * (Sub-Task 1.4.4, HT-SIM-01).
 *
 * <p>Uses Java's {@code L64X128MixRandom} LXM generator rather than an unseeded or wall-clock
 * generator so that identical seeds always produce identical noise, jitter, and dropout streams
 * across repeated runs.
 */
public final class SeededRandomFactory {

  /** Standard Java LXM generator algorithm with 192-bit state and deterministic seeding. */
  public static final String ALGORITHM = "L64X128MixRandom";

  private static final RandomGeneratorFactory<RandomGenerator> FACTORY =
      RandomGeneratorFactory.of(ALGORITHM);

  private SeededRandomFactory() {}

  /** Creates a new deterministic {@link RandomGenerator} initialized from {@code seed}. */
  public static RandomGenerator create(long seed) {
    return FACTORY.create(seed);
  }
}
