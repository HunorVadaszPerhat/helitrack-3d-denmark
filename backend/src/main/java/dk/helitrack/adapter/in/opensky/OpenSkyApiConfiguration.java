package dk.helitrack.adapter.in.opensky;

import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.http.HttpClient;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Spring wiring for the OpenSky Network {@code /states/all} client, retry policy, and feed health
 * (1.3.2 and 1.3.5). The live mapper and client exist only for {@code
 * helitrack.traffic.source=opensky}; with the default {@code simulator} the simulated client
 * takes their place (1.4.3). Feed health stays available in both modes.
 */
@Configuration
@EnableConfigurationProperties({OpenSkyApiProperties.class, OpenSkyResilienceProperties.class})
public class OpenSkyApiConfiguration {

  @Bean
  @ConditionalOnProperty(prefix = "helitrack.traffic", name = "source", havingValue = "opensky")
  OpenSkyStateVectorMapper openSkyStateVectorMapper(
      OpenSkyApiProperties properties, MeterRegistry meterRegistry) {
    SurveillanceSource liveSource = SurveillanceSource.live(properties.sourceId());
    return new OpenSkyStateVectorMapper(liveSource, new RejectionCounter(), meterRegistry);
  }

  @Bean
  OpenSkyFeedHealthMonitor openSkyFeedHealthMonitor(
      OpenSkyApiProperties apiProperties,
      OpenSkyResilienceProperties resilienceProperties,
      MeterRegistry meterRegistry,
      Clock clock) {
    return new OpenSkyFeedHealthMonitor(
        apiProperties.sourceId(),
        resilienceProperties.staleFailureThreshold(),
        resilienceProperties.staleAfter(),
        meterRegistry,
        clock);
  }

  @Bean("openskyFeed")
  OpenSkyFeedHealthIndicator openSkyFeedHealthIndicator(
      OpenSkyFeedHealthMonitor feedHealthMonitor) {
    return new OpenSkyFeedHealthIndicator(feedHealthMonitor);
  }

  @Bean
  @ConditionalOnProperty(prefix = "helitrack.traffic", name = "source", havingValue = "opensky")
  OpenSkyStateClient openSkyStateClient(
      RestClient.Builder restClientBuilder,
      OpenSkyTokenProvider tokenProvider,
      OpenSkyStateVectorMapper mapper,
      OpenSkyApiProperties properties,
      OpenSkyResilienceProperties resilienceProperties,
      MeterRegistry meterRegistry,
      Clock clock) {
    HttpClient httpClient =
        HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(properties.readTimeout());

    RestClient restClient = restClientBuilder.requestFactory(requestFactory).build();
    OpenSkyStateClient rawClient =
        new RestClientOpenSkyStateClient(restClient, tokenProvider, mapper, properties, clock);
    return new RetryingOpenSkyStateClient(rawClient, resilienceProperties, meterRegistry);
  }
}
