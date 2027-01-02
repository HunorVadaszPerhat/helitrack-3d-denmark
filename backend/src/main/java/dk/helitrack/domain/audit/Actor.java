package dk.helitrack.domain.audit;

import java.util.Objects;

/** A user in one of the functions of the organisation. */
public record Actor(String userName, String role) {

  public Actor {
    Objects.requireNonNull(userName, "userName must not be null");
    Objects.requireNonNull(role, "role must not be null");
  }
}
