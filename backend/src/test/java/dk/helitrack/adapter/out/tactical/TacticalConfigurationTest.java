package dk.helitrack.adapter.out.tactical;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.application.tactical.TacticalExchangeService;
import dk.helitrack.application.traffic.FakeIdentityLog;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.application.traffic.TrackQueryService;
import dk.helitrack.domain.airpicture.Identity;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Icao24;
import java.time.Clock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Uses the real {@code application.yaml}, because its defaults are what protects us. */
class TacticalConfigurationTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withInitializer(new ConfigDataApplicationContextInitializer())
          .withBean(Clock.class, Clock::systemUTC)
          .withBean(
              TrackQueryService.class,
              () -> {
                InMemoryTrackStore store = new InMemoryTrackStore();
                return new TrackQueryService(
                    store,
                    FakeIdentityLog.serviceFor(store, Clock.systemUTC()),
                    Clock.systemUTC());
              })
          .withUserConfiguration(TacticalConfiguration.class);

  @Test
  @DisplayName("HT-RAP-03: by default the exchange is off and no identity is released")
  void offByDefault() {
    runner.run(
        context -> {
          assertThat(context).hasNotFailed().doesNotHaveBean(CotServer.class);
          TacticalExchangeService exchange = context.getBean(TacticalExchangeService.class);
          assertThat(exchange.isEnabled()).isFalse();
          assertThat(exchange.policy().identities()).isEmpty();
        });
  }

  @Test
  void readsTheReleaseRule() {
    runner
        .withPropertyValues(
            "helitrack.tactical.enabled=true",
            "helitrack.tactical.port=0",
            "helitrack.tactical.provenance=LIVE",
            "helitrack.tactical.release-identities=NEUTRAL,FRIEND",
            "helitrack.tactical.withheld-addresses=458801, 458802")
        .run(
            context -> {
              assertThat(context).hasSingleBean(CotServer.class);
              var policy = context.getBean(TacticalExchangeService.class).policy();
              assertThat(policy.provenance()).isEqualTo(DataProvenance.LIVE);
              assertThat(policy.identities())
                  .containsExactlyInAnyOrder(Identity.NEUTRAL, Identity.FRIEND);
              assertThat(policy.withheld())
                  .containsExactlyInAnyOrder(Icao24.of("458801"), Icao24.of("458802"));
            });
  }

  @Test
  void aMistakeInTheRuleStopsTheBackend() {
    for (String mistake :
        new String[] {
          "release-identities=NEUTRL", "withheld-addresses=45880", "provenance=REPLAY"
        }) {
      runner
          .withPropertyValues("helitrack.tactical." + mistake)
          .run(context -> assertThat(context).as(mistake).hasFailed());
    }
  }
}
