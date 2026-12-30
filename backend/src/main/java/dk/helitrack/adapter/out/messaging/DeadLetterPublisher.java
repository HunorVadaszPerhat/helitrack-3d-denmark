package dk.helitrack.adapter.out.messaging;

import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;

/**
 * Publishes unprocessable poison records onto {@link HeliTrackTopics#SURVEILLANCE_RAW_DLT} with
 * structured diagnostic headers ({@link DeadLetterHeaders}) so malformed frames are isolated
 * without halting the main surveillance stream (Sub-Task 2.1.4, HT-EVT-03).
 */
public class DeadLetterPublisher implements AutoCloseable {

  private static final long PUBLISH_TIMEOUT_SECONDS = 3L;

  private final Producer<String, byte[]> producer;
  private final String deadLetterTopic;

  public DeadLetterPublisher(String bootstrapServers) {
    this(
        new KafkaProducer<>(
            SurveillanceRawKafkaProducer.idempotentProducerProperties(bootstrapServers)),
        HeliTrackTopics.SURVEILLANCE_RAW_DLT);
  }

  public DeadLetterPublisher(Producer<String, byte[]> producer, String deadLetterTopic) {
    this.producer = Objects.requireNonNull(producer, "producer must not be null");
    this.deadLetterTopic =
        Objects.requireNonNull(deadLetterTopic, "deadLetterTopic must not be null");
  }

  /**
   * Synchronously publishes {@code failedRecord} to the dead-letter topic with failure metadata
   * attached in Kafka headers. Blocks until acknowledged by the broker so the caller never commits
   * the main consumer offset before the poison message is durably stored in the DLT.
   */
  public RecordMetadata publish(
      ConsumerRecord<String, byte[]> failedRecord,
      String reason,
      Throwable failure,
      int attempts,
      Instant failedAt) {
    Objects.requireNonNull(failedRecord, "failedRecord must not be null");
    Objects.requireNonNull(reason, "reason must not be null");
    Objects.requireNonNull(failure, "failure must not be null");
    Objects.requireNonNull(failedAt, "failedAt must not be null");

    ProducerRecord<String, byte[]> dltRecord =
        new ProducerRecord<>(deadLetterTopic, failedRecord.key(), failedRecord.value());
    DeadLetterHeaders.putUtf8(dltRecord.headers(), DeadLetterHeaders.REASON, reason);
    DeadLetterHeaders.putUtf8(
        dltRecord.headers(), DeadLetterHeaders.EXCEPTION_CLASS, failure.getClass().getName());
    DeadLetterHeaders.putUtf8(
        dltRecord.headers(), DeadLetterHeaders.ORIGINAL_TOPIC, failedRecord.topic());
    DeadLetterHeaders.putUtf8(
        dltRecord.headers(),
        DeadLetterHeaders.ORIGINAL_PARTITION,
        Integer.toString(failedRecord.partition()));
    DeadLetterHeaders.putUtf8(
        dltRecord.headers(),
        DeadLetterHeaders.ORIGINAL_OFFSET,
        Long.toString(failedRecord.offset()));
    DeadLetterHeaders.putUtf8(
        dltRecord.headers(), DeadLetterHeaders.ATTEMPTS, Integer.toString(attempts));
    DeadLetterHeaders.putUtf8(
        dltRecord.headers(), DeadLetterHeaders.FAILED_AT, failedAt.toString());

    try {
      return producer.send(dltRecord).get(PUBLISH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    } catch (Exception ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      throw new IllegalStateException(
          String.format(
              "Failed to publish poison record from %s-%d@%d to DLT %s",
              failedRecord.topic(),
              failedRecord.partition(),
              failedRecord.offset(),
              deadLetterTopic),
          ex);
    }
  }

  @Override
  public void close() {
    producer.close();
  }
}
