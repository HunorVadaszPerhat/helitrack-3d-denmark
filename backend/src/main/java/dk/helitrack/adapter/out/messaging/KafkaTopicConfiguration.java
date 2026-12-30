package dk.helitrack.adapter.out.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares the three core ADR-0005 Kafka topics when {@code helitrack.kafka.enabled=true}
 * (Sub-Task 2.1.1). Disabled by default when running without a broker so lightweight unit tests
 * stay fast and isolated.
 */
@Configuration
@ConditionalOnProperty(prefix = "helitrack.kafka", name = "enabled", havingValue = "true")
public class KafkaTopicConfiguration {

  @Bean
  NewTopic surveillanceRawTopic() {
    return HeliTrackTopics.surveillanceRawTopic(
        HeliTrackTopics.DEFAULT_PARTITIONS, HeliTrackTopics.DEFAULT_REPLICATION_FACTOR);
  }

  @Bean
  NewTopic surveillanceRawDltTopic() {
    return HeliTrackTopics.surveillanceRawDltTopic(
        HeliTrackTopics.DEFAULT_PARTITIONS, HeliTrackTopics.DEFAULT_REPLICATION_FACTOR);
  }

  @Bean
  NewTopic trackStateTopic() {
    return HeliTrackTopics.trackStateTopic(
        HeliTrackTopics.DEFAULT_PARTITIONS, HeliTrackTopics.DEFAULT_REPLICATION_FACTOR);
  }

  @Bean
  NewTopic alertEventTopic() {
    return HeliTrackTopics.alertEventTopic(
        HeliTrackTopics.DEFAULT_PARTITIONS, HeliTrackTopics.DEFAULT_REPLICATION_FACTOR);
  }
}
