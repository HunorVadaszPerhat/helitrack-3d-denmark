package dk.helitrack.adapter.in.websocket;

import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.application.live.LiveAirspacePicture;
import dk.helitrack.application.live.LiveTrackMessages.LiveResumeResponse;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackDelta;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackItem;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackSnapshot;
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
    AirspaceRegion region = AirspaceRegion.fromId(regionId);
    return picture.snapshot(region);
  }

  /**
   * Resumes a reconnecting client from {@code lastSequence}, returning either missing deltas or a
   * full snapshot fallback without requiring a page reload ({@code HT-LIV-03}).
   */
  @SubscribeMapping("/airspace.{region}/resume.{lastSequence}")
  public LiveResumeResponse subscribeRegionResume(
      @DestinationVariable("region") String regionId,
      @DestinationVariable("lastSequence") long lastSequence) {
    AirspaceRegion region = AirspaceRegion.fromId(regionId);
    return picture.resume(region, lastSequence);
  }

  /** Applies an aircraft upsert and broadcasts all emitted numbered deltas to region topics. */
  public List<LiveTrackDelta> publishUpsert(LiveTrackItem item) {
    List<LiveTrackDelta> deltas = picture.applyUpsert(item);
    for (LiveTrackDelta delta : deltas) {
      messagingTemplate.convertAndSend(deltaDestination(delta.region()), delta);
    }
    return deltas;
  }

  /** Applies an aircraft removal and broadcasts all emitted numbered deltas to region topics. */
  public List<LiveTrackDelta> publishRemove(String trackKey) {
    List<LiveTrackDelta> deltas = picture.applyRemove(trackKey);
    for (LiveTrackDelta delta : deltas) {
      messagingTemplate.convertAndSend(deltaDestination(delta.region()), delta);
    }
    return deltas;
  }

  public static String deltaDestination(String regionId) {
    return "/topic/airspace." + regionId;
  }

  public static String snapshotDestination(String regionId) {
    return "/app/airspace." + regionId + "/snapshot";
  }

  public static String resumeDestination(String regionId, long lastSequence) {
    return "/app/airspace." + regionId + "/resume." + lastSequence;
  }
}
