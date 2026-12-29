package dk.helitrack.adapter.in.opensky;

import io.micrometer.core.instrument.MeterRegistry;
import java.net.http.HttpClient;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Spring wiring for the OpenSky Network OAuth2 client-credentials token pipeline (1.3.1). */
@Configuration
@EnableConfigurationProperties(OpenSkyOAuthProperties.class)
public class OpenSkyOAuthConfiguration {

  @Bean
  @ConditionalOnMissingBean
  Clock systemUtcClock() {
    return Clock.systemUTC();
  }

  @Bean
  OpenSkyTokenClient openSkyTokenClient(
      RestClient.Builder restClientBuilder, OpenSkyOAuthProperties properties) {
    HttpClient httpClient =
        HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(properties.readTimeout());

    RestClient restClient = restClientBuilder.requestFactory(requestFactory).build();
    return new RestClientOpenSkyTokenClient(restClient, properties);
  }

  @Bean
  OpenSkyTokenManager openSkyTokenManager(
      OpenSkyTokenClient tokenClient,
      OpenSkyOAuthProperties properties,
      MeterRegistry meterRegistry,
      Clock clock) {
    return new OpenSkyTokenManager(tokenClient, properties.refreshMargin(), meterRegistry, clock);
  }
}
