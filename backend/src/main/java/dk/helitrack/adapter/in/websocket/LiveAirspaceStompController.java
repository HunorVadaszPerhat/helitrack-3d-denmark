package dk.helitrack.adapter.in.websocket;

import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.application.live.LiveAirspacePicture;
import dk.helitrack.application.live.LiveAirspacePicture.Change;
import dk.helitrack.application.live.LiveTrackMessages.LiveResumeResponse;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackDelta;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackItem;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackSnapshot;
import dk.helitrack.domain.release.ReleaseLabel;
import java.util.List;
import java.util.Objects;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.annotation.SubscribeMapping;
import org.springframework.stereotype.Controller;

/**
 * STOMP controller serving per-region full snapshots on subscribe ({@code
 * /app/airspace.{region}/snapshot}), reconnect gap recovery ({@code
 * /app/airspace.{region}/resume.{lastSequence}}), and numbered delta broadcasts to {@code
 * /topic/airspace.{region}} (Sub-Tasks 2.3.1 &amp; 2.3.3, ADR-0008, {@code HT-LIV-03}).
 *
 * <p>These are for everybody who may see the picture, and have open aircraft only. The complete
 * picture has the same destinations with {@code restricted.} in front (Sub-Task 3.6.3). A message to
 * a topic goes to all its subscribers, so there has to be one for each clearance.
 */
@Controller
public class LiveAirspaceStompController {

  private final LiveAirspacePicture picture;
  private final SimpMessagingTemplate messagingTemplate;

  public LiveAirspaceStompController(
      LiveAirspacePicture picture, SimpMessagingTemplate messagingTemplate) {
    this.picture = Objects.requireNonNull(picture, "picture must not be null");
    this.messagingTemplate =
        Objects.requireNonNull(messagingTemplate, "messagingTemplate must not be null");
  }

  /** Returns the current atomic region snapshot immediately when a client subscribes. */
  @SubscribeMapping("/airspace.{region}/snapshot")
  public LiveTrackSnapshot subscribeRegionSnapshot(@DestinationVariable("region") String regionId) {
    return picture.snapshot(ReleaseLabel.OPEN, AirspaceRegion.fromId(regionId));
  }

  /** As above, with restricted aircraft. {@link StompTokenGuard} checks who may subscribe. */
  @SubscribeMapping("/restricted.airspace.{region}/snapshot")
  public LiveTrackSnapshot subscribeRestrictedSnapshot(
      @DestinationVariable("region") String regionId) {
    return picture.snapshot(ReleaseLabel.RESTRICTED, AirspaceRegion.fromId(regionId));
  }

  /**
   * Resumes a reconnecting client from {@code lastSequence}, returning either missing deltas or a
   * full snapshot fallback without requiring a page reload ({@code HT-LIV-03}).
   */
  @SubscribeMapping("/airspace.{region}/resume.{lastSequence}")
  public LiveResumeResponse subscribeRegionResume(
      @DestinationVariable("region") String regionId,
      @DestinationVariable("lastSequence") long lastSequence) {
    return picture.resume(ReleaseLabel.OPEN, AirspaceRegion.fromId(regionId), lastSequence);
  }

  @SubscribeMapping("/restricted.airspace.{region}/resume.{lastSequence}")
  public LiveResumeResponse subscribeRestrictedResume(
      @DestinationVariable("region") String regionId,
      @DestinationVariable("lastSequence") long lastSequence) {
    return picture.resume(ReleaseLabel.RESTRICTED, AirspaceRegion.fromId(regionId), lastSequence);
  }

  /** Applies an aircraft upsert and broadcasts all emitted numbered deltas to region topics. */
  public void publishUpsert(LiveTrackItem item) {
    picture.applyUpsert(item).forEach(this::publish);
  }

  /** Applies an aircraft removal and broadcasts all emitted numbered deltas to region topics. */
  public void publishRemove(String trackKey) {
    picture.applyRemove(trackKey).forEach(this::publish);
  }

  private void publish(Change change) {
    messagingTemplate.convertAndSend(
        deltaDestination(change.clearance(), change.delta().region()), change.delta());
  }

  static String deltaDestination(ReleaseLabel clearance, String regionId) {
    return switch (clearance) {
      case OPEN -> "/topic/airspace." + regionId;
      case RESTRICTED -> "/topic/restricted.airspace." + regionId;
    };
  }

  public static String snapshotDestination(String regionId) {
    return "/app/airspace." + regionId + "/snapshot";
  }

  public static String resumeDestination(String regionId, long lastSequence) {
    return "/app/airspace." + regionId + "/resume." + lastSequence;
  }
}
