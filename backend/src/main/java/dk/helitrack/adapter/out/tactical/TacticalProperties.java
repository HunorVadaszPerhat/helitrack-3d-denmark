package dk.helitrack.adapter.out.tactical;

import dk.helitrack.domain.airpicture.Identity;
import dk.helitrack.domain.model.DataProvenance;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the tactical exchange (Sub-Task 3.3.5). By default it is off and releases nothing.
 *
 * @param releaseIdentities identities that may leave; see {@code ReleasePolicy}
 * @param withheldAddresses ICAO addresses of aircraft that never leave
 */
@ConfigurationProperties(prefix = "helitrack.tactical")
public record TacticalProperties(
    @DefaultValue("false") boolean enabled,
    @DefaultValue("8087") int port,
    @DefaultValue("SIMULATED") DataProvenance provenance,
    @DefaultValue Set<Identity> releaseIdentities,
    @DefaultValue Set<String> withheldAddresses) {}
