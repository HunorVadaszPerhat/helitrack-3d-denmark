package dk.helitrack.adapter.in.messaging;

import com.google.protobuf.InvalidProtocolBufferException;
import dk.helitrack.adapter.out.messaging.EventPipelineMetrics;
import dk.helitrack.adapter.out.messaging.HeliTrackTopics;
import dk.helitrack.adapter.out.messaging.SurveillanceEventMapper;
import dk.helitrack.adapter.out.messaging.proto.v1.SurveillanceRawEvent;
import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.domain.classification.HelicopterClassifier;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.SurveillanceSource;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Feeds the tracks of your own 1090 MHz receiver from {@link HeliTrackTopics#SURVEILLANCE_RAW} into
 * the {@link TrackStore}, which {@code GET /api/v1/tracks} and the 3D globe read (Sub-Task 3.2.6).
 *
 * <p>The radio frames themselves are decoded in the isolated surveillance gateway process; this
 * class only ever sees validated events. It is off unless {@code helitrack.receiver.enabled=true},
 * because it needs Kafka.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "helitrack.receiver", name = "enabled", havingValue = "true")
public class OwnReceiverTrackFeeder {

  /**
   * An aircraft that left radio range stays on screen this long, marked STALE after 60 s, and is
   * then removed. Real traffic never stops bringing new addresses, so without this the picture and
   * the memory would only grow.
   */
  static final Duration DROP_AFTER = Duration.ofMinutes(5);

  private static final Logger log = LoggerFactory.getLogger(OwnReceiverTrackFeeder.class);

  private final TrackStore trackStore;
  private final HelicopterClassifier classifier;
  private final EventPipelineMetrics metrics;
  private final Clock clock;
  private final String sourceId;

  public OwnReceiverTrackFeeder(
      TrackStore trackStore,
      HelicopterClassifier classifier,
      EventPipelineMetrics metrics,
      Clock clock,
      @Value("${helitrack.receiver.source-id}") String sourceId) {
    this.trackStore = Objects.requireNonNull(trackStore, "trackStore must not be null");
    this.classifier = Objects.requireNonNull(classifier, "classifier must not be null");
    this.metrics = Objects.requireNonNull(metrics, "metrics must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.sourceId = SurveillanceSource.live(sourceId).sourceId(); // Same normal form as events.
  }

  /**
   * Applies one event to the live picture.
   *
   * <p>The track store lives in the memory of this process, so every backend instance needs every
   * event: each start uses its own consumer group and begins at the newest event.
   */
  @KafkaListener(
      topics = HeliTrackTopics.SURVEILLANCE_RAW,
      groupId = "helitrack-own-receiver-${random.uuid}",
      properties = {
        "auto.offset.reset=latest",
        "value.deserializer=org.apache.kafka.common.serialization.ByteArrayDeserializer"
      })
  public void onEvent(ConsumerRecord<String, byte[]> record) {
    PositionReport report;
    Integer emitterCategory;
    try {
      SurveillanceRawEvent event = SurveillanceRawEvent.parseFrom(record.value());
      if (!sourceId.equals(event.getSource().getSourceId())) {
        return; // Other sources reach the track store on their own path.
      }
      report = SurveillanceEventMapper.toDomain(event);
      emitterCategory = event.hasEmitterCategory() ? event.getEmitterCategory() : null;
    } catch (InvalidProtocolBufferException | RuntimeException ex) {
      // Skipped here; SurveillanceRawBatchConsumer owns the dead-letter topic (HT-EVT-03).
      log.warn(
          "Skipped unreadable event {}-{}@{}: {}",
          record.topic(),
          record.partition(),
          record.offset(),
          ex.getMessage());
      return;
    }
    if (report.source().provenance() == DataProvenance.REPLAY) {
      return; // Replay must never reach the live picture (Design Rule 6).
    }

    trackStore.upsert(report, classifier.classify(report.icao24(), emitterCategory));
    metrics.recordEventAge(
        EventPipelineMetrics.HOP_KAFKA_CONSUME, report.ageAt(clock.instant()));
  }

  @Scheduled(fixedDelayString = "PT10S")
  void dropLostTracks() {
    for (SurveillanceSource source :
        new SurveillanceSource[] {
          SurveillanceSource.live(sourceId), SurveillanceSource.simulated(sourceId)
        }) {
      trackStore.removeOlderThan(source, clock.instant().minus(DROP_AFTER));
    }
  }
}
