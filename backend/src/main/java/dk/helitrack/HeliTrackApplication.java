package dk.helitrack;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the HeliTrack 3D Denmark core backend service.
 *
 * <p>Training project only; not for navigation or operational air traffic control.
 */
@SpringBootApplication
public class HeliTrackApplication {

  public static void main(String[] args) {
    SpringApplication.run(HeliTrackApplication.class, args);
  }
}
