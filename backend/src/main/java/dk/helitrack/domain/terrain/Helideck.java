package dk.helitrack.domain.terrain;

import dk.helitrack.domain.obstacle.Utm32Projection;
import java.util.Arrays;
import java.util.List;

/** An offshore landing site, in UTM zone 32N. */
public record Helideck(String name, double eastMetres, double northMetres) {

  /**
   * Reads a list such as {@code "Deck-A 56.00 7.70; Deck-B 55.70 4.80"}: name, latitude and
   * longitude.
   */
  public static List<Helideck> parse(String list) {
    return Arrays.stream(list.split(";"))
        .map(String::strip)
        .filter(entry -> !entry.isEmpty())
        .map(Helideck::parseOne)
        .toList();
  }

  private static Helideck parseOne(String entry) {
    String[] parts = entry.split("\\s+");
    try {
      if (parts.length == 3) {
        Utm32Projection.Utm32Point place =
            Utm32Projection.wgs84ToUtm32(
                Double.parseDouble(parts[1]), Double.parseDouble(parts[2]));
        if (OpenSea.contains(place.eastingMetres(), place.northingMetres())) {
          return new Helideck(parts[0], place.eastingMetres(), place.northingMetres());
        }
      }
    } catch (IllegalArgumentException ex) {
      // Reported below, together with every other mistake.
    }
    throw new IllegalArgumentException(
        "Not a helideck in the North Sea (name latitude longitude): " + entry);
  }
}
