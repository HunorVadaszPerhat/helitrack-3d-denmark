package dk.helitrack.domain.offshore;

import dk.helitrack.domain.model.Wgs84Position;
import java.util.regex.Pattern;

/** A place on the route of an offshore flight (Sub-Task 3.5.1). */
public record Place(Kind kind, String name, Wgs84Position position) {

  public enum Kind {
    AERODROME,
    HELIDECK,
    /** A reporting point on the way, without a landing. */
    POINT;

    public boolean isLanding() {
      return this != POINT;
    }
  }

  private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} ./_-]{0,31}");

  /** The North Sea and Denmark. Finds latitude and longitude in the wrong order. */
  private static final double SOUTH = 50;
  private static final double NORTH = 63;
  private static final double WEST = -5;
  private static final double EAST = 17;

  public Place {
    FlightPlan.check(kind != null, "Say whether each place is an aerodrome, a helideck or a point");
    name = name == null ? "" : name.strip();
    FlightPlan.check(
        NAME.matcher(name).matches(),
        "Each place needs a name of up to 32 letters, digits, spaces, '.', '/', '_' or '-'");
    FlightPlan.check(position != null, name + " needs a position");
    FlightPlan.check(
        position.latitudeDegrees() > SOUTH
            && position.latitudeDegrees() < NORTH
            && position.longitudeDegrees() > WEST
            && position.longitudeDegrees() < EAST,
        name + " is not in the North Sea region. Check latitude and longitude");
  }
}
