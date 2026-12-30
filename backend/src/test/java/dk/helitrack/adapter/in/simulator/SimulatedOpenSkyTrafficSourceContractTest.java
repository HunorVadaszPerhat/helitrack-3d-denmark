package dk.helitrack.adapter.in.simulator;

import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.OpenSkyStateClient;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Random;

/**
 * Runs {@link TrafficSourceContractTest} against {@link SimulatedOpenSkyStateClient} with the
 * default (imperfect) sensor and all five Danish scenarios (Sub-Task 1.4.3). The assertions are
 * identical to the live run.
 */
class SimulatedOpenSkyTrafficSourceContractTest extends TrafficSourceContractTest {

  @Override
  Instant startTime() {
    return Instant.parse("2026-12-29T08:00:00Z");
  }

  @Override
  OpenSkyStateClient createClient(MutableTestClock clock) throws Exception {
    // Default noise, delay and dropout stay on; only the random dropout is made harmless so the
    // contract assertions never depend on a lucky seed.
    SensorModelProperties sensor =
        SensorModelProperties.defaults().withDropout(0.0, Duration.ZERO);
    OpenSkyStateVectorMapper mapper =
        new OpenSkyStateVectorMapper(
            SurveillanceSource.simulated(SimulatorTrafficConfiguration.SIMULATED_SOURCE_ID),
            new RejectionCounter(),
            new SimpleMeterRegistry());
    return new SimulatedOpenSkyStateClient(
        DanishScenarioCatalog.loadAll(),
        new SensorModel(sensor, new Random(sensor.seed())),
        mapper,
        clock,
        GeoBoundingBox.DENMARK);
  }

  @Override
  void warmUp(MutableTestClock clock) {
    clock.advance(Duration.ofMinutes(10));
  }

  @Override
  DataProvenance expectedProvenance() {
    return DataProvenance.SIMULATED;
  }
}
