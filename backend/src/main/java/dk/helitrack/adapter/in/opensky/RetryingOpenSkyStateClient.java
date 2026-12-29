package dk.helitrack.adapter.in.opensky;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryListener;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryState;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.core.retry.Retryable;

/**
 * Decorator around {@link OpenSkyStateClient} using Spring Framework 7.1's built-in {@link
 * RetryTemplate} and {@link RetryPolicy} with exponential backoff and randomized jitter (Sub-Task
 * 1.3.5).
 *
 * <p>Retries only transient transport failures and upstream 5xx errors; HTTP 429 rate limits ({@link
 * OpenSkyRateLimitException}) and non-retryable 4xx responses are never retried here so the credit
 * budget scheduler obeys {@code Retry-After} immediately.
 */
public class RetryingOpenSkyStateClient implements OpenSkyStateClient {

  public static final String METRIC_RETRY_ATTEMPTS = "helitrack.opensky.retry.attempts";

  private static final Logger log = LoggerFactory.getLogger(RetryingOpenSkyStateClient.class);

  private final OpenSkyStateClient delegate;
  private final RetryTemplate retryTemplate;

  public RetryingOpenSkyStateClient(
      OpenSkyStateClient delegate,
      OpenSkyResilienceProperties properties,
      MeterRegistry meterRegistry) {
    this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
    Objects.requireNonNull(properties, "properties must not be null");
    Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");

    Counter retryAttemptCounter =
        Counter.builder(METRIC_RETRY_ATTEMPTS)
            .description("OpenSky /states/all retry attempts by outcome")
            .tag("outcome", "retry")
            .register(meterRegistry);

    Counter exhaustedCounter =
        Counter.builder(METRIC_RETRY_ATTEMPTS)
            .description("OpenSky /states/all retry attempts by outcome")
            .tag("outcome", "exhausted")
            .register(meterRegistry);

    RetryPolicy policy =
        RetryPolicy.builder()
            .maxRetries(properties.maxRetries())
            .delay(properties.initialDelay())
            .jitter(properties.jitter())
            .multiplier(properties.multiplier())
            .maxDelay(properties.maxDelay())
            .timeout(properties.retryTimeout())
            .excludes(OpenSkyRateLimitException.class)
            .predicate(RetryingOpenSkyStateClient::isTransientFailure)
            .build();

    RetryTemplate template = new RetryTemplate(policy);
    template.setRetryListener(
        new RetryListener() {
          @Override
          public void beforeRetry(RetryPolicy p, Retryable<?> retryable, RetryState state) {
            retryAttemptCounter.increment();
            log.debug(
                "Retrying OpenSky /states/all call (retryCount={})", state.getRetryCount());
          }

          @Override
          public void onRetryPolicyExhaustion(
              RetryPolicy p, Retryable<?> retryable, RetryException exception) {
            exhaustedCounter.increment();
            log.warn(
                "OpenSky /states/all retries exhausted after {} retries: {}",
                exception.getRetryCount(),
                exception.getLastException() != null
                    ? exception.getLastException().getMessage()
                    : exception.getMessage());
          }
        });
    this.retryTemplate = template;
  }

  @Override
  public OpenSkyPollResult fetchStates() {
    java.util.function.Supplier<OpenSkyPollResult> supplier = delegate::fetchStates;
    return retryTemplate.invoke(supplier);
  }

  @Override
  public OpenSkyPollResult fetchStates(GeoBoundingBox boundingBox) {
    java.util.function.Supplier<OpenSkyPollResult> supplier =
        () -> delegate.fetchStates(boundingBox);
    return retryTemplate.invoke(supplier);
  }

  /**
   * Returns {@code true} only for transient transport failures ({@code httpStatus == -1}) and
   * upstream 5xx server errors; excludes HTTP 429 and client 4xx errors.
   */
  static boolean isTransientFailure(Throwable throwable) {
    if (throwable instanceof OpenSkyRateLimitException) {
      return false;
    }
    if (throwable instanceof OpenSkyApiException apiEx) {
      int status = apiEx.httpStatus();
      return status < 0 || status >= 500;
    }
    if (throwable instanceof OpenSkyTokenException) {
      // Retry transient token endpoint hiccups unless credentials are simply unconfigured.
      String msg = throwable.getMessage();
      return msg == null || !msg.contains("not configured");
    }
    return false;
  }
}
