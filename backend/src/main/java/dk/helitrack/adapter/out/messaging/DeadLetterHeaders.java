package dk.helitrack.adapter.out.messaging;

import java.nio.charset.StandardCharsets;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;

/**
 * Standard Kafka header names and UTF-8 helpers attached to every dead-lettered poison message on
 * {@link HeliTrackTopics#SURVEILLANCE_RAW_DLT} (Sub-Task 2.1.4, HT-EVT-03).
 */
public final class DeadLetterHeaders {

  /** Concise human-readable reason why the message was rejected and isolated. */
  public static final String REASON = "x-helitrack-dlt-reason";

  /** Fully qualified exception class name raised during decode or validation. */
  public static final String EXCEPTION_CLASS = "x-helitrack-dlt-exception";

  /** Source Kafka topic where the poison message originated. */
  public static final String ORIGINAL_TOPIC = "x-helitrack-dlt-original-topic";

  /** Source Kafka partition number. */
  public static final String ORIGINAL_PARTITION = "x-helitrack-dlt-original-partition";

  /** Source Kafka offset inside the original partition. */
  public static final String ORIGINAL_OFFSET = "x-helitrack-dlt-original-offset";

  /** Total bounded attempts executed before routing to the dead-letter topic. */
  public static final String ATTEMPTS = "x-helitrack-dlt-attempts";

  /** ISO-8601 UTC timestamp when the poison message was routed to the dead-letter topic. */
  public static final String FAILED_AT = "x-helitrack-dlt-failed-at";

  private DeadLetterHeaders() {}

  public static void putUtf8(Headers headers, String name, String value) {
    if (value != null) {
      headers.add(name, value.getBytes(StandardCharsets.UTF_8));
    }
  }

  public static String getUtf8(Headers headers, String name) {
    Header header = headers.lastHeader(name);
    if (header == null || header.value() == null) {
      return null;
    }
    return new String(header.value(), StandardCharsets.UTF_8);
  }
}
