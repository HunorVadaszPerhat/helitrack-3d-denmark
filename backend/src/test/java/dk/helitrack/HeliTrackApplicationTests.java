package dk.helitrack;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.PrintWriter;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Verifies the Sub-Task 1.2.1 skeleton contract: Java 25 virtual threads enabled, liveness isolated
 * from database outages, and readiness transitioning UP -> DOWN -> UP without restarting the
 * service.
 */
@SpringBootTest(
    properties = {
      "spring.main.allow-bean-definition-overriding=true",
      "spring.config.import=",
      "spring.flyway.enabled=false",
      "spring.jpa.hibernate.ddl-auto=none",
      "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
      "helitrack.simulator.feeder.enabled=false"
    })
class HeliTrackApplicationTests {

  @Autowired private WebApplicationContext webApplicationContext;

  @Autowired
  @org.springframework.beans.factory.annotation.Qualifier("applicationTaskExecutor")
  private AsyncTaskExecutor applicationTaskExecutor;

  @Autowired private ToggleableDataSource dataSource;

  @Autowired private dk.helitrack.adapter.in.opensky.OpenSkyFeedHealthMonitor feedHealthMonitor;

  @AfterEach
  void restoreHealthyDatabase() {
    dataSource.setHealthy(true);
  }

  @Test
  void virtualThreadsAreEnabledOnJava25() throws Exception {
    assertThat(Runtime.version().feature()).isGreaterThanOrEqualTo(25);

    CompletableFuture<Boolean> ranOnVirtualThread = new CompletableFuture<>();
    applicationTaskExecutor.execute(
        () -> ranOnVirtualThread.complete(Thread.currentThread().isVirtual()));

    assertThat(ranOnVirtualThread.get(5, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void readinessTurnsDownWhenDatabaseStopsAndRecoversWithoutRestart() throws Exception {
    MockMvc mockMvc = administrator();

    // 1. Both probes start UP with a reachable database.
    mockMvc
        .perform(get("/actuator/health/liveness"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"));

    mockMvc
        .perform(get("/actuator/health/readiness"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"))
        .andExpect(jsonPath("$.components.db.status").value("UP"));

    // 2. Simulate PostgreSQL stopping: readiness turns 503 DOWN while liveness stays 200 UP.
    dataSource.setHealthy(false);

    mockMvc
        .perform(get("/actuator/health/liveness"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"));

    mockMvc
        .perform(get("/actuator/health/readiness"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.status").value("DOWN"))
        .andExpect(jsonPath("$.components.db.status").value("DOWN"));

    // 3. Simulate PostgreSQL starting again: readiness recovers to 200 UP without restarting.
    dataSource.setHealthy(true);

    mockMvc
        .perform(get("/actuator/health/readiness"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"))
        .andExpect(jsonPath("$.components.db.status").value("UP"));
  }

  @Test
  void feedStaleStatusIsVisibleToOperatorsWhileServiceProbesStayUp() throws Exception {
    MockMvc mockMvc = administrator();
    java.time.Instant now = java.time.Instant.now();

    // Record 3 consecutive failed polls (HT-ING-02) -> feed becomes STALE.
    feedHealthMonitor.recordFailure(now, "Simulated connection cut #1");
    feedHealthMonitor.recordFailure(now.plusSeconds(30), "Simulated connection cut #2");
    feedHealthMonitor.recordFailure(now.plusSeconds(60), "Simulated connection cut #3");

    // Operator REST endpoint and Actuator health visibly report STALE.
    mockMvc
        .perform(get("/api/v1/feeds/status"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].feedId").value("opensky-live"))
        .andExpect(jsonPath("$[0].state").value("STALE"))
        .andExpect(jsonPath("$[0].consecutiveFailures").value(3));

    mockMvc
        .perform(get("/actuator/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.components.openskyFeed.status").value("STALE"));

    // Service liveness and readiness stay 200 UP so the backend keeps running.
    mockMvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
    mockMvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());

    // Recording a successful poll recovers operator status to HEALTHY / UP automatically.
    feedHealthMonitor.recordSuccess(now.plusSeconds(90));

    mockMvc
        .perform(get("/api/v1/feeds/status"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].state").value("HEALTHY"))
        .andExpect(jsonPath("$[0].consecutiveFailures").value(0));

    mockMvc
        .perform(get("/actuator/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.components.openskyFeed.status").value("UP"));
  }

  /** Only an administrator sees the parts (Sub-Task 3.6.2). */
  private MockMvc administrator() {
    return MockMvcBuilders.webAppContextSetup(webApplicationContext)
        .defaultRequest(
            get("/").principal(new TestingAuthenticationToken("op-7", null, "RUN_SYSTEM")))
        .build();
  }

  @TestConfiguration
  static class ToggleableDataSourceConfig {
    @Bean
    @Primary
    ToggleableDataSource dataSource() {
      return new ToggleableDataSource();
    }
  }

  /** Minimal JDBC DataSource stub whose connectivity can be toggled during readiness tests. */
  static final class ToggleableDataSource implements DataSource {

    private final AtomicBoolean healthy = new AtomicBoolean(true);

    void setHealthy(boolean healthy) {
      this.healthy.set(healthy);
    }

    @Override
    public Connection getConnection() throws SQLException {
      if (!healthy.get()) {
        throw new SQLException("Simulated PostgreSQL outage");
      }
      DatabaseMetaData metaData =
          (DatabaseMetaData)
              Proxy.newProxyInstance(
                  DatabaseMetaData.class.getClassLoader(),
                  new Class<?>[] {DatabaseMetaData.class},
                  (proxy, method, args) ->
                      switch (method.getName()) {
                        case "getDatabaseProductName" -> "PostgreSQL";
                        case "getDatabaseProductVersion" -> "17.12";
                        default -> null;
                      });
      return (Connection)
          Proxy.newProxyInstance(
              Connection.class.getClassLoader(),
              new Class<?>[] {Connection.class},
              (proxy, method, args) ->
                  switch (method.getName()) {
                    case "isValid" -> healthy.get();
                    case "getMetaData" -> metaData;
                    case "isClosed" -> false;
                    case "close" -> null;
                    default -> null;
                  });
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
      return getConnection();
    }

    @Override
    public PrintWriter getLogWriter() {
      return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) {}

    @Override
    public void setLoginTimeout(int seconds) {}

    @Override
    public int getLoginTimeout() {
      return 0;
    }

    @Override
    public Logger getParentLogger() {
      return Logger.getGlobal();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
      throw new SQLException("Not a wrapper for " + iface.getName());
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
      return false;
    }
  }
}
