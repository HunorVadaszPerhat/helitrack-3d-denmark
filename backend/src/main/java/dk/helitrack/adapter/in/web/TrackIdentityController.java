package dk.helitrack.adapter.in.web;

import dk.helitrack.application.traffic.IdentityService;
import dk.helitrack.domain.airpicture.Identity;
import java.security.Principal;
import java.util.List;
import java.util.Objects;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sets the identity of a track by hand and shows its history (Sub-Task 3.3.3).
 *
 * <p>{@code operatorId} is the user name from the access token. Before Sub-Task 3.6.1 it was typed.
 */
@RestController
@RequestMapping("/api/v1/tracks/{systemTrackNumber}/identity")
public class TrackIdentityController {

  private final IdentityService identityService;

  public TrackIdentityController(IdentityService identityService) {
    this.identityService =
        Objects.requireNonNull(identityService, "identityService must not be null");
  }

  /** The {@code icao24} is the aircraft on the operator's screen; it has to match the track. */
  public record SetIdentityRequest(
      String icao24, Identity identity, String reason) {}

  public record ReleaseIdentityRequest(String icao24, String reason) {}

  public record IdentityChangeView(String previous, TrackIdentityView current) {}

  @PostMapping
  public TrackIdentityView set(
      @PathVariable int systemTrackNumber,
      @RequestBody SetIdentityRequest request,
      Principal operator) {
    return TrackIdentityView.from(
        identityService.setByHand(
            systemTrackNumber,
            request.icao24(),
            request.identity(),
            request.reason(),
            operator.getName()));
  }

  @PostMapping("/release")
  public TrackIdentityView release(
      @PathVariable int systemTrackNumber,
      @RequestBody ReleaseIdentityRequest request,
      Principal operator) {
    return TrackIdentityView.from(
        identityService.releaseToRules(
            systemTrackNumber, request.icao24(), request.reason(), operator.getName()));
  }

  @GetMapping("/history")
  public List<IdentityChangeView> history(@PathVariable int systemTrackNumber) {
    return identityService.history(systemTrackNumber).stream()
        .map(
            change ->
                new IdentityChangeView(
                    change.previous().name(), TrackIdentityView.from(change.current())))
        .toList();
  }
}
