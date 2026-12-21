package com.keyloop.scheduler;

import static org.junit.jupiter.api.Assertions.*;

import java.net.*;
import java.net.http.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookingApiIntegrationTest {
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
    return client.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/appointments"))
            .header("Content-Type", "application/json")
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
