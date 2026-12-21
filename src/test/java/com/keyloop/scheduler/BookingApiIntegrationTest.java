package com.keyloop.scheduler;

import static org.junit.jupiter.api.Assertions.*;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.*;
import java.net.http.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(BookingApiIntegrationTest.TestClockConfiguration.class)
class BookingApiIntegrationTest {
  @TestConfiguration
  static class TestClockConfiguration {
    @Bean
    @Primary
    AdjustableClock testClock() {
      return new AdjustableClock();
    }
  }

  static class AdjustableClock extends Clock {
    private volatile Duration offset = Duration.ZERO;

    void setOffset(Duration value) {
      offset = value;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return Clock.offset(Clock.system(zone), offset);
    }

    @Override
    public Instant instant() {
      return Instant.now().plus(offset);
    }
  }

  static final GenericContainer<?> db;

  static {
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    db =
        new GenericContainer<>(DockerImageName.parse("postgres:17.7"))
            .withEnv("POSTGRES_DB", "scheduler")
            .withEnv("POSTGRES_USER", "scheduler")
            .withEnv("POSTGRES_PASSWORD", "test-only")
            .withExposedPorts(5432)
            .waitingFor(
                org.testcontainers.containers.wait.strategy.Wait.forLogMessage(
                    ".*database system is ready to accept connections.*\\s", 2));
    db.start();
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry r) {
    r.add("spring.datasource.url", BookingApiIntegrationTest::url);
    r.add("spring.datasource.username", () -> "scheduler");
    r.add("spring.datasource.password", () -> "test-only");
  }

  static String url() {
    return "jdbc:postgresql://" + db.getHost() + ":" + db.getMappedPort(5432) + "/scheduler";
  }

  @AfterAll
  static void cleanup() {
    db.stop();
  }

  @LocalServerPort int port;
  @Autowired MeterRegistry metrics;
  @Autowired AdjustableClock clock;
  static final String CUSTOMER_ID = "11111111-1111-4111-8111-111111111111",
      VEHICLE_ID = "22222222-2222-4222-8222-222222222222",
      DEALERSHIP_ID = "33333333-3333-4333-8333-333333333333",
      SERVICE_TYPE_ID = "44444444-4444-4444-8444-444444444444";
  final HttpClient client = HttpClient.newHttpClient();

  Connection connection() throws SQLException {
    return DriverManager.getConnection(url(), "scheduler", "test-only");
  }

  void sql(String s) throws SQLException {
    try (var c = connection();
        var st = c.createStatement()) {
      st.execute(s);
    }
  }

  @BeforeEach
  void reset() throws Exception {
    clock.setOffset(Duration.ZERO);
    sql("DELETE FROM idempotency_record");
    sql("DELETE FROM appointment");
    sql(
        "DELETE FROM technician_qualification WHERE"
            + " technician_id='88888888-8888-4888-8888-888888888888'");
    sql("DELETE FROM technician WHERE id='88888888-8888-4888-8888-888888888888'");
    sql("DELETE FROM service_bay WHERE id='88888888-8888-4888-8888-888888888888'");
    sql("DELETE FROM customer WHERE id='99999999-9999-4999-8999-999999999999'");
  }

  String json(String customer, String service, String start) {
    return "{\"customerId\":\""
        + customer
        + "\",\"vehicleId\":\""
        + VEHICLE_ID
        + "\",\"dealershipId\":\""
        + DEALERSHIP_ID
        + "\",\"serviceTypeId\":\""
        + service
        + "\",\"startTime\":\""
        + start
        + "\"}";
  }

  HttpResponse<String> post(String body) throws Exception {
    return postWithKey(body, UUID.randomUUID().toString());
  }

  HttpResponse<String> postWithKey(String body, String key) throws Exception {
    return client.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/appointments"))
            .header("Content-Type", "application/json")
            .header("Idempotency-Key", key)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  HttpResponse<String> get(String path) throws Exception {
    return client.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  static final String REQUESTED_START = "2099-01-01T09:00:00Z";

  @Test
  void unknownRouteAndUnsupportedMethodReturnClientErrors() throws Exception {
    var missing = get("/no-such-route");
    assertEquals(404, missing.statusCode());
    assertTrue(missing.body().contains("NOT_FOUND"));
    var unsupported =
        client.send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/appointments"))
                .PUT(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertEquals(405, unsupported.statusCode());
    assertTrue(unsupported.body().contains("METHOD_NOT_ALLOWED"));
    assertTrue(unsupported.headers().firstValue("Allow").orElse("").contains("POST"));
  }

  @Test
  void createRetrieveAndBoundaries() throws Exception {
    var first = post(json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START));
    assertEquals(201, first.statusCode(), first.body());
    var location = first.headers().firstValue("location").orElseThrow();
    var retrieved = get(location);
    assertEquals(200, retrieved.statusCode());
    assertEquals(first.body(), retrieved.body());
    assertEquals(
        409, post(json(CUSTOMER_ID, SERVICE_TYPE_ID, "2099-01-01T09:30:00Z")).statusCode());
    assertEquals(
        201, post(json(CUSTOMER_ID, SERVICE_TYPE_ID, "2099-01-01T10:00:00Z")).statusCode());
    assertEquals(
        404, get("/api/v1/appointments/99999999-9999-4999-8999-999999999999").statusCode());
  }

  @Test
  void rejectsInvalidInput() throws Exception {
    assertEquals(400, post("{}").statusCode());
    assertEquals(400, post("{").statusCode());
    assertEquals(400, post(json(CUSTOMER_ID, SERVICE_TYPE_ID, "2099-01-01T09:00:00")).statusCode());
    assertEquals(
        422, post(json(CUSTOMER_ID, SERVICE_TYPE_ID, "2000-01-01T09:00:00Z")).statusCode());
    assertEquals(
        404,
        post(json(CUSTOMER_ID, "99999999-9999-4999-8999-999999999999", REQUESTED_START))
            .statusCode());
    sql("INSERT INTO customer VALUES ('99999999-9999-4999-8999-999999999999','Other')");
    assertEquals(
        422,
        post(json("99999999-9999-4999-8999-999999999999", SERVICE_TYPE_ID, REQUESTED_START))
            .statusCode());
  }

  @Test
  void noQualificationMeansNoBooking() throws Exception {
    sql("DELETE FROM technician_qualification");
    try {
      assertEquals(409, post(json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START)).statusCode());
    } finally {
      sql(
          "INSERT INTO technician_qualification VALUES"
              + " ('55555555-5555-4555-8555-555555555555','77777777-7777-4777-8777-777777777777')");
    }
  }

  @Test
  void unexpectedErrorsHaveSafeCorrelatedDiagnostics() throws Exception {
    Logger logger = (Logger) LoggerFactory.getLogger(ApiErrors.class);
    ListAppender<ILoggingEvent> events = new ListAppender<>();
    events.start();
    logger.addAppender(events);
    String key = UUID.randomUUID().toString();
    String body = json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START);
    sql(
        "CREATE FUNCTION diagnostic_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE"
            + " EXCEPTION 'private-sentinel'; END $$");
    sql(
        "CREATE TRIGGER diagnostic_failure_trigger BEFORE INSERT ON appointment FOR EACH ROW"
            + " EXECUTE FUNCTION diagnostic_failure()");
    try {
      var response = postWithKey(body, key);
      assertEquals(500, response.statusCode());
      String correlation = response.headers().firstValue("X-Correlation-Id").orElseThrow();
      assertFalse(response.body().contains("private-sentinel"));
      assertEquals(1, events.list.size());
      var event = events.list.getFirst();
      assertEquals("request.failed", event.getFormattedMessage());
      assertTrue(
          event.getKeyValuePairs().stream()
              .anyMatch(
                  pair -> pair.key.equals("correlationId") && pair.value.equals(correlation)));
      assertTrue(
          event.getKeyValuePairs().stream().anyMatch(pair -> pair.key.equals("exceptionType")));
      String logged = event.getFormattedMessage() + event.getKeyValuePairs();
      assertFalse(logged.contains("private-sentinel"));
      assertFalse(logged.contains(key));
      assertFalse(logged.contains(body));
      assertNull(event.getThrowableProxy());
    } finally {
      logger.detachAppender(events);
      events.stop();
      sql("DROP TRIGGER diagnostic_failure_trigger ON appointment");
      sql("DROP FUNCTION diagnostic_failure()");
    }
  }

  @Test
  void databaseFailureLeavesNoAppointment() throws Exception {
    sql(
        "CREATE FUNCTION fail_booking() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE"
            + " EXCEPTION 'forced failure'; END $$");
    sql(
        "CREATE TRIGGER fail_booking_trigger BEFORE INSERT ON appointment FOR EACH ROW EXECUTE"
            + " FUNCTION fail_booking()");
    try {
      assertEquals(500, post(json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START)).statusCode());
      try (var c = connection();
          var st = c.createStatement();
          var rs = st.executeQuery("SELECT count(*) FROM appointment")) {
        rs.next();
        assertEquals(0, rs.getInt(1));
      }
    } finally {
      sql("DROP TRIGGER fail_booking_trigger ON appointment");
      sql("DROP FUNCTION fail_booking()");
    }
  }

  @Test
  void keyValidationReplayAndMismatch() throws Exception {
    var body = json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START);
    var missing =
        client.send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/appointments"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertEquals(400, missing.statusCode());
    assertEquals(400, postWithKey(body, "bad-key").statusCode());
    String key = UUID.randomUUID().toString();
    var original = postWithKey(body, key);
    assertEquals(201, original.statusCode(), original.body());
    var replay = postWithKey(json(CUSTOMER_ID, SERVICE_TYPE_ID, "2099-01-01T16:00:00+07:00"), key);
    assertEquals(original.statusCode(), replay.statusCode());
    assertEquals(original.body(), replay.body());
    assertEquals(
        original.headers().firstValue("location"), replay.headers().firstValue("location"));
    assertEquals(
        409,
        postWithKey(json(CUSTOMER_ID, SERVICE_TYPE_ID, "2099-01-01T10:00:00Z"), key).statusCode());
    assertEquals(1, count("appointment"));
  }

  @Test
  void replayReturnsCurrentAppointmentRepresentation() throws Exception {
    String key = UUID.randomUUID().toString();
    String body = json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START);
    var original = postWithKey(body, key);
    assertEquals(201, original.statusCode());
    sql("UPDATE appointment SET ends_at = ends_at + interval '30 minutes'");
    var replay = postWithKey(body, key);
    assertEquals(201, replay.statusCode());
    assertEquals(
        original.headers().firstValue("location"), replay.headers().firstValue("location"));
    assertNotEquals(original.body(), replay.body());
    assertEquals(get(replay.headers().firstValue("location").orElseThrow()).body(), replay.body());
    assertEquals(1, count("appointment"));
  }

  @Test
  void replayStillWorksAfterRequestedTimeHasPassed() throws Exception {
    String key = UUID.randomUUID().toString();
    Instant start =
        Instant.now().plus(Duration.ofDays(1)).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    String body = json(CUSTOMER_ID, SERVICE_TYPE_ID, start.toString());
    var original = postWithKey(body, key);
    assertEquals(201, original.statusCode());
    clock.setOffset(Duration.ofDays(2));
    var replay = postWithKey(body, key);
    assertEquals(201, replay.statusCode());
    assertEquals(original.body(), replay.body());
  }

  @Test
  void failedAttemptReleasesClaim() throws Exception {
    assertEquals(201, post(json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START)).statusCode());
    String key = UUID.randomUUID().toString();
    assertEquals(
        409, postWithKey(json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START), key).statusCode());
    assertEquals(0, keyCount(key));
    sql("DELETE FROM idempotency_record");
    sql("DELETE FROM appointment");
    assertEquals(
        201, postWithKey(json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START), key).statusCode());
  }

  @Test
  void failureAfterAppointmentInsertRollsBackBothRecords() throws Exception {
    String key = UUID.randomUUID().toString();
    double createdBefore = outcomeCount("created"), errorBefore = outcomeCount("unexpected_error");
    sql(
        "CREATE FUNCTION fail_completion() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE"
            + " EXCEPTION 'forced completion failure'; END $$");
    sql(
        "CREATE TRIGGER fail_completion_trigger BEFORE UPDATE ON idempotency_record FOR EACH ROW"
            + " EXECUTE FUNCTION fail_completion()");
    try {
      assertEquals(
          500, postWithKey(json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START), key).statusCode());
      assertEquals(0, count("appointment"));
      assertEquals(0, keyCount(key));
      assertEquals(createdBefore, outcomeCount("created"));
      assertEquals(errorBefore + 1, outcomeCount("unexpected_error"));
    } finally {
      sql("DROP TRIGGER fail_completion_trigger ON idempotency_record");
      sql("DROP FUNCTION fail_completion()");
    }
  }

  int count(String table) throws Exception {
    try (var c = connection();
        var st = c.createStatement();
        var rs = st.executeQuery("SELECT count(*) FROM " + table)) {
      rs.next();
      return rs.getInt(1);
    }
  }

  int keyCount(String key) throws Exception {
    try (var c = connection();
        var st = c.prepareStatement("SELECT count(*) FROM idempotency_record WHERE key=?::uuid")) {
      st.setString(1, key);
      try (var rs = st.executeQuery()) {
        rs.next();
        return rs.getInt(1);
      }
    }
  }

  @Test
  void concurrentMatchingKeyReplaysOneBooking() throws Exception {
    verifyConcurrentKey(false);
  }

  @Test
  void concurrentDifferentRequestsRejectKeyReuse() throws Exception {
    verifyConcurrentKey(true);
  }

  void verifyConcurrentKey(boolean different) throws Exception {
    String key = UUID.randomUUID().toString();
    String firstBody = json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START);
    String secondBody =
        different ? json(CUSTOMER_ID, SERVICE_TYPE_ID, "2099-01-01T10:00:00Z") : firstBody;
    try (Connection lock = connection()) {
      lock.setAutoCommit(false);
      try (var st = lock.createStatement()) {
        st.executeQuery("SELECT id FROM dealership WHERE id='" + DEALERSHIP_ID + "' FOR UPDATE");
      }
      var executor = Executors.newFixedThreadPool(2);
      try {
        var first = executor.submit(() -> postWithKey(firstBody, key));
        awaitWaiter("dealership%FOR UPDATE");
        var second = executor.submit(() -> postWithKey(secondBody, key));
        awaitWaiter("idempotency_record%ON CONFLICT");
        lock.commit();
        var a = first.get(15, TimeUnit.SECONDS);
        var b = second.get(15, TimeUnit.SECONDS);
        assertEquals(201, a.statusCode());
        assertEquals(different ? 409 : 201, b.statusCode());
        if (!different) {
          assertEquals(a.body(), b.body());
          assertEquals(a.headers().firstValue("location"), b.headers().firstValue("location"));
        }
        assertEquals(1, count("appointment"));
        assertEquals(1, keyCount(key));
      } finally {
        executor.shutdownNow();
      }
    }
  }

  void awaitWaiter(String queryPattern) throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
    while (System.nanoTime() < deadline) {
      try (var c = connection();
          var statement =
              c.prepareStatement(
                  "SELECT count(*) FROM pg_stat_activity WHERE datname='scheduler' AND"
                      + " wait_event_type='Lock' AND query LIKE ?")) {
        statement.setString(1, "%" + queryPattern + "%");
        try (var rows = statement.executeQuery()) {
          rows.next();
          if (rows.getInt(1) > 0) return;
        }
      }
      Thread.sleep(50);
    }
    fail("Expected a database lock waiter for " + queryPattern);
  }

  @Test
  void keyWaitTimeoutCanBeRetriedAfterRollback() throws Exception {
    double temporaryBefore = outcomeCount("temporary_failure");
    String key = UUID.randomUUID().toString();
    sql(
        "CREATE FUNCTION short_key_wait() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN PERFORM"
            + " set_config('lock_timeout', '500ms', true); RETURN NEW; END $$");
    sql(
        "CREATE TRIGGER short_key_wait_trigger BEFORE INSERT ON idempotency_record FOR EACH ROW"
            + " EXECUTE FUNCTION short_key_wait()");
    try (Connection lock = connection()) {
      lock.setAutoCommit(false);
      try (var statement =
          lock.prepareStatement(
              "INSERT INTO idempotency_record(key, request_fingerprint, created_at) VALUES"
                  + " (?::uuid, 'pending', now())")) {
        statement.setString(1, key);
        statement.executeUpdate();
      }
      assertEquals(
          503, postWithKey(json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START), key).statusCode());
      assertEquals(temporaryBefore + 1, outcomeCount("temporary_failure"));
      lock.rollback();
    } finally {
      sql("DROP TRIGGER short_key_wait_trigger ON idempotency_record");
      sql("DROP FUNCTION short_key_wait()");
    }
    assertEquals(
        201, postWithKey(json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START), key).statusCode());
    assertEquals(1, count("appointment"));
  }

  double outcomeCount(String outcome) {
    var counter = metrics.find("scheduler.booking.outcomes").tag("outcome", outcome).counter();
    return counter == null ? 0 : counter.count();
  }

  @Test
  void observabilityRecordsSafeCorrelatedOutcomesAndHttpTiming() throws Exception {
    Logger logger = (Logger) LoggerFactory.getLogger(BookingObservabilityFilter.class);
    ListAppender<ILoggingEvent> events = new ListAppender<>();
    events.start();
    logger.addAppender(events);
    String key = UUID.randomUUID().toString();
    String body = json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START);
    long httpBefore =
        metrics.find("http.server.requests").timers().stream()
            .mapToLong(timer -> timer.count())
            .sum();
    double createdBefore = outcomeCount("created"), replayBefore = outcomeCount("replay");
    double capacityBefore = outcomeCount("capacity_conflict"),
        keyBefore = outcomeCount("key_conflict");
    try {
      var created = postWithKey(body, key);
      var replay = postWithKey(body, key);
      var capacity = post(body);
      var mismatch = postWithKey(json(CUSTOMER_ID, SERVICE_TYPE_ID, "2099-01-01T10:00:00Z"), key);
      assertEquals(201, created.statusCode());
      assertEquals(201, replay.statusCode());
      assertEquals(409, capacity.statusCode());
      assertEquals(409, mismatch.statusCode());
      String firstId = created.headers().firstValue("X-Correlation-Id").orElseThrow();
      String secondId = replay.headers().firstValue("X-Correlation-Id").orElseThrow();
      assertNotEquals(firstId, secondId);
      assertEquals(createdBefore + 1, outcomeCount("created"));
      assertEquals(replayBefore + 1, outcomeCount("replay"));
      assertEquals(capacityBefore + 1, outcomeCount("capacity_conflict"));
      assertEquals(keyBefore + 1, outcomeCount("key_conflict"));
      assertTrue(
          events.list.stream()
              .anyMatch(
                  event ->
                      event.getKeyValuePairs().stream()
                          .anyMatch(
                              pair ->
                                  pair.key.equals("correlationId") && pair.value.equals(firstId))));
      var metricsResponse = get("/actuator/metrics/scheduler.booking.outcomes");
      assertEquals(200, metricsResponse.statusCode());
      assertTrue(metricsResponse.body().contains("scheduler.booking.outcomes"));
      assertEquals(4, events.list.size());
      assertTrue(
          events.list.stream()
              .anyMatch(
                  event ->
                      event.getKeyValuePairs().stream()
                          .anyMatch(
                              pair ->
                                  pair.key.equals("correlationId")
                                      && pair.value.equals(secondId))));
      String allLogs =
          events.list.stream()
              .map(event -> event.getFormattedMessage() + event.getKeyValuePairs())
              .reduce("", String::concat);
      assertFalse(allLogs.contains(key));
      assertFalse(allLogs.contains(body));
      assertTrue(
          metrics.find("http.server.requests").timers().stream()
                  .mapToLong(timer -> timer.count())
                  .sum()
              >= httpBefore + 4);
      assertTrue(
          metrics.find("scheduler.booking.outcomes").counters().stream()
              .flatMap(counter -> counter.getId().getTags().stream())
              .noneMatch(
                  tag ->
                      tag.getValue().contains(CUSTOMER_ID)
                          || tag.getValue().contains(key)
                          || tag.getValue().contains(firstId)));
    } finally {
      logger.detachAppender(events);
      events.stop();
    }
  }

  @Test
  void concurrentRequestsWithOnePair() throws Exception {
    verifyConcurrentBookings(false);
  }

  @Test
  void concurrentRequestsWithTwoPairs() throws Exception {
    verifyConcurrentBookings(true);
  }

  void verifyConcurrentBookings(boolean twoResourcePairs) throws Exception {
    if (twoResourcePairs) {
      sql(
          "INSERT INTO technician VALUES ('88888888-8888-4888-8888-888888888888','"
              + DEALERSHIP_ID
              + "','Second')");
      sql(
          "INSERT INTO service_bay VALUES ('88888888-8888-4888-8888-888888888888','"
              + DEALERSHIP_ID
              + "','Second')");
      sql(
          "INSERT INTO technician_qualification VALUES"
              + " ('88888888-8888-4888-8888-888888888888','77777777-7777-4777-8777-777777777777')");
    }
    try (Connection lock = connection()) {
      lock.setAutoCommit(false);
      try (var st = lock.createStatement()) {
        st.executeQuery("SELECT id FROM dealership WHERE id='" + DEALERSHIP_ID + "' FOR UPDATE");
      }
      var executor = Executors.newFixedThreadPool(2);
      try {
        CountDownLatch start = new CountDownLatch(1);
        Callable<HttpResponse<String>> call =
            () -> {
              start.await();
              return post(json(CUSTOMER_ID, SERVICE_TYPE_ID, REQUESTED_START));
            };
        var a = executor.submit(call);
        var b = executor.submit(call);
        start.countDown();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        int waiters = 0;
        while (System.nanoTime() < deadline) {
          try (var c = connection();
              var st = c.createStatement();
              var rs =
                  st.executeQuery(
                      "SELECT count(*) FROM pg_stat_activity WHERE datname='scheduler' AND"
                          + " wait_event_type='Lock' AND query LIKE '%dealership%FOR UPDATE%'")) {
            rs.next();
            waiters = rs.getInt(1);
          }
          if (waiters >= 2) break;
          Thread.sleep(50);
        }
        assertTrue(
            waiters >= 2, "Both booking requests should be waiting on the held dealership lock");
        lock.commit();
        var statuses =
            List.of(
                a.get(15, TimeUnit.SECONDS).statusCode(), b.get(15, TimeUnit.SECONDS).statusCode());
        assertEquals(twoResourcePairs ? 2 : 1, statuses.stream().filter(x -> x == 201).count());
        assertEquals(twoResourcePairs ? 0 : 1, statuses.stream().filter(x -> x == 409).count());
        try (var c = connection();
            var st = c.createStatement();
            var rs =
                st.executeQuery(
                    "SELECT count(*),count(distinct technician_id),count(distinct service_bay_id)"
                        + " FROM appointment")) {
          rs.next();
          assertEquals(twoResourcePairs ? 2 : 1, rs.getInt(1));
          assertEquals(rs.getInt(1), rs.getInt(2));
          assertEquals(rs.getInt(1), rs.getInt(3));
        }
      } finally {
        executor.shutdownNow();
      }
    }
  }
}
