package dk.helitrack.adapter.in.web;

import com.zaxxer.hikari.HikariDataSource;
import dk.helitrack.adapter.out.audit.SignedCheckpointFile;
import dk.helitrack.adapter.out.persistence.JdbcAuditStore;
import dk.helitrack.application.audit.AuditTrail;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;

/** Wiring and timing of the audit trail (Sub-Task 3.6.4). */
@Configuration
public class AuditConfiguration {

  @Bean
  SignedCheckpointFile auditCheckpoints(
      @Value("${helitrack.audit.directory}") String directory,
      @Value("${helitrack.audit.signing-key}") String signingKey) {
    // As text, because Spring takes a Path for the address of something on the web server.
    return new SignedCheckpointFile(Path.of(directory), signingKey);
  }

  /**
   * The only connection that can add records. It is not a bean of type DataSource: nothing else
   * should find it.
   */
  @Bean
  AuditWriter auditWriter(
      @Value("${spring.datasource.url:}") String url,
      @Value("${helitrack.audit.username}") String userName,
      @Value("${helitrack.audit.password}") String password) {
    HikariDataSource connections = new HikariDataSource();
    connections.setPoolName("helitrack-audit");
    connections.setJdbcUrl(url);
    connections.setUsername(userName);
    connections.setPassword(password);
    // The chain has one end, so there is one writer.
    connections.setMaximumPoolSize(1);
    connections.setConnectionTimeout(3000);
    connections.setValidationTimeout(2000);
    connections.setInitializationFailTimeout(-1);
    return new AuditWriter(connections);
  }

  record AuditWriter(HikariDataSource connections) implements AutoCloseable {
    @Override
    public void close() {
      connections.close();
    }
  }

  @Bean
  AuditTrail auditTrail(
      AuditWriter writer, JdbcTemplate reader, SignedCheckpointFile checkpoints, Clock clock) {
    return new AuditTrail(
        new JdbcAuditStore(new JdbcTemplate(writer.connections()), reader), checkpoints, clock);
  }

  @Bean
  AuditTimer auditTimer(AuditTrail trail) {
    return new AuditTimer(trail);
  }

  /**
   * Stores what waits every 10 seconds, writes a checkpoint every minute, and checks all records
   * every hour.
   *
   * <p>It has a thread of its own, for the same reason as the identity rules: a database that does
   * not answer must not hold up the others.
   */
  static final class AuditTimer implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(AuditTimer.class);

    private static final Duration INTERVAL = Duration.ofSeconds(10);
    private static final Duration CHECKPOINT = Duration.ofMinutes(1);
    private static final Duration CHECK = Duration.ofHours(1);

    private final AuditTrail trail;
    private final CountDownLatch stop = new CountDownLatch(1);
    private final Thread thread;

    AuditTimer(AuditTrail trail) {
      this.trail = trail;
      this.thread = Thread.ofVirtual().name("audit-trail").start(this::run);
    }

    private void run() {
      Instant nextCheckpoint = Instant.MIN;
      Instant nextCheck = Instant.MIN;
      try {
        while (!stop.await(INTERVAL.toMillis(), TimeUnit.MILLISECONDS)) {
          Instant now = Instant.now();
          attempt("store what waits", trail::storeWaiting);
          if (!now.isBefore(nextCheckpoint) && attempt("write a checkpoint", trail::checkpoint)) {
            nextCheckpoint = now.plus(CHECKPOINT);
          }
          if (!now.isBefore(nextCheck) && attempt("check the records", trail::check)) {
            nextCheck = now.plus(CHECK);
          }
        }
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }

    /** Whatever happens, the next round comes. */
    private static boolean attempt(String what, Runnable work) {
      try {
        work.run();
        return true;
      } catch (RuntimeException ex) {
        log.error(
            "The audit trail cannot {}: {}",
            what,
            NestedExceptionUtils.getMostSpecificCause(ex).toString());
        return false;
      }
    }

    @Override
    public void destroy() throws InterruptedException {
      // No interrupt: in the middle of a checkpoint, Java would close the file for good.
      stop.countDown();
      // Only one of them may store at a time.
      thread.join();
      attempt("write the last checkpoint", trail::close);
    }
  }
}
