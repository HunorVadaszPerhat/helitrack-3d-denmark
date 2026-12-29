package dk.helitrack.adapter.in.opensky;

import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.http.HttpClient;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Spring wiring for the OpenSky Network {@code /states/all} state-vector client (1.3.2). */
@Configuration
@EnableConfigurationProperties(OpenSkyApiProperties.class)
public class OpenSkyApiConfiguration {

  @Bean
  OpenSkyStateVectorMapper openSkyStateVectorMapper(
      OpenSkyApiProperties properties, MeterRegistry meterRegistry) {
    SurveillanceSource liveSource = SurveillanceSource.live(properties.sourceId());
    return new OpenSkyStateVectorMapper(liveSource, new RejectionCounter(), meterRegistry);
  }

  @Bean
  OpenSkyStateClient openSkyStateClient(
      RestClient.Builder restClientBuilder,
      OpenSkyTokenProvider tokenProvider,
      OpenSkyStateVectorMapper mapper,
      OpenSkyApiProperties properties,
      Clock clock) {
    HttpClient httpClient =
        HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(properties.readTimeout());

    RestClient restClient = restClientBuilder.requestFactory(requestFactory).build();
    return new RestClientOpenSkyStateClient(
        restClient, tokenProvider, mapper, properties, clock);
  }
}
