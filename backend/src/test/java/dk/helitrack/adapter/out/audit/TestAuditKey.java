package dk.helitrack.adapter.out.audit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;
import org.springframework.test.context.support.TestPropertySourceUtils;

/**
 * Gives every server in a test a key and a directory of its own for the audit trail (Sub-Task
 * 3.6.4). Without them, the backend does not start. {@code META-INF/spring.factories} names it.
 */
public final class TestAuditKey implements ContextCustomizerFactory {

  private record Customizer() implements ContextCustomizer {
    @Override
    public void customizeContext(
        ConfigurableApplicationContext context, MergedContextConfiguration configuration) {
      try {
        Path directory = Files.createDirectories(Path.of("target", "audit"));
        TestPropertySourceUtils.addInlinedPropertiesToEnvironment(
            context,
            "helitrack.audit.directory=" + Files.createTempDirectory(directory, "test"),
            "helitrack.audit.signing-key=" + UUID.randomUUID() + UUID.randomUUID());
      } catch (IOException ex) {
        throw new UncheckedIOException(ex);
      }
    }
  }

  @Override
  public ContextCustomizer createContextCustomizer(
      Class<?> testClass, List<ContextConfigurationAttributes> attributes) {
    return new Customizer();
  }
}
