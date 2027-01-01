package dk.helitrack.domain.altimetry;

import java.util.List;

/** An aerodrome and its published elevation above mean sea level. */
public record Aerodrome(
    String icaoCode, double latitudeDegrees, double longitudeDegrees, double elevationMetres) {

  /** Danish aerodromes with helicopter traffic, from the Danish AIP. */
  public static final List<Aerodrome> DANISH =
      List.of(
          new Aerodrome("EKRK", 55.5856, 12.1314, 44.5), // Roskilde (146 ft)
          new Aerodrome("EKCH", 55.6159, 12.6454, 5.2), // Kastrup (17 ft)
          new Aerodrome("EKEB", 55.5259, 8.5534, 29.6), // Esbjerg (97 ft)
          new Aerodrome("EKKA", 56.2975, 9.1246, 51.8), // Karup (170 ft)
          new Aerodrome("EKYT", 57.0928, 9.8492, 3.0), // Aalborg (10 ft)
          new Aerodrome("EKBI", 55.7403, 9.1518, 75.3), // Billund (247 ft)
          new Aerodrome("EKSP", 55.2256, 9.2639, 43.0), // Skrydstrup (141 ft)
          new Aerodrome("EKRN", 55.0633, 14.7596, 15.8), // Bornholm (52 ft)
          new Aerodrome("EKOD", 55.4767, 10.3309, 17.1)); // Odense (56 ft)
}
