package com.keyloop.scheduler;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.*;
import java.util.TimeZone;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

class SchemaIntegrationTest {
  static GenericContainer<?> db =
      new GenericContainer<>(DockerImageName.parse("postgres:17.7"))
          .withEnv("POSTGRES_DB", "scheduler")
          .withEnv("POSTGRES_USER", "scheduler")
          .withEnv("POSTGRES_PASSWORD", "test-only")
          .withExposedPorts(5432)
          .waitingFor(
              org.testcontainers.containers.wait.strategy.Wait.forLogMessage(
                  ".*database system is ready to accept connections.*\\s", 2));
  static String url;
  static Connection c;
  static final String C = "11111111-1111-4111-8111-111111111111",
      V = "22222222-2222-4222-8222-222222222222",
      D = "33333333-3333-4333-8333-333333333333",
      S = "44444444-4444-4444-8444-444444444444",
      T = "55555555-5555-4555-8555-555555555555",
      B = "66666666-6666-4666-8666-666666666666";

  @BeforeAll
  static void start() throws Exception {
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    db.start();
    url = "jdbc:postgresql://" + db.getHost() + ":" + db.getMappedPort(5432) + "/scheduler";
    Flyway.configure().dataSource(url, "scheduler", "test-only").load().migrate();
    c = DriverManager.getConnection(url, "scheduler", "test-only");
  }

  @AfterAll
  static void stop() throws Exception {
    if (c != null) c.close();
    db.stop();
  }

  @BeforeEach
  void reset() throws Exception {
    exec("DELETE FROM appointment");
    exec("DELETE FROM technician WHERE id = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'");
    exec("DELETE FROM service_bay WHERE id = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'");
    exec("DELETE FROM dealership WHERE id = '99999999-9999-4999-8999-999999999999'");
    exec("DELETE FROM customer WHERE id = '99999999-9999-4999-8999-999999999999'");
  }

  static void exec(String sql) throws SQLException {
    try (Statement st = c.createStatement()) {
      st.execute(sql);
    }
  }

  static String appt(
      String id,
      String customer,
      String vehicle,
      String dealership,
      String service,
      String tech,
      String bay,
      String start,
      String end) {
    return "INSERT INTO appointment VALUES ('"
        + id
        + "','"
        + customer
        + "','"
        + vehicle
        + "','"
        + dealership
        + "','"
        + service
        + "','"
        + tech
        + "','"
        + bay
        + "','"
        + start
        + "','"
        + end
        + "',now())";
  }

  static final String A = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
      X = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
      N = "99999999-9999-4999-8999-999999999999",
      START = "2030-01-01 09:00+00",
      END = "2030-01-01 10:00+00";

  @Test
  void seedAndRepeatMigration() throws Exception {
    try (var st = c.createStatement();
        var rs =
            st.executeQuery(
                "SELECT count(*) FROM service_type s JOIN technician_qualification tq ON"
                    + " tq.qualification_id=s.required_qualification_id JOIN technician t ON"
                    + " t.id=tq.technician_id JOIN service_bay b ON b.dealership_id=t.dealership_id"
                    + " JOIN vehicle v ON true JOIN customer c ON c.id=v.customer_id")) {
      rs.next();
      assertTrue(rs.getInt(1) > 0);
    }
    assertEquals(
        0,
        Flyway.configure()
            .dataSource(url, "scheduler", "test-only")
            .load()
            .migrate()
            .migrationsExecuted);
  }

  @Test
  void invalidReferencesAndRelationships() throws Exception {
    exec("INSERT INTO dealership VALUES ('" + N + "','Other') ON CONFLICT DO NOTHING");
    exec("INSERT INTO technician VALUES ('" + X + "','" + N + "','Other') ON CONFLICT DO NOTHING");
    exec("INSERT INTO service_bay VALUES ('" + X + "','" + N + "','Other') ON CONFLICT DO NOTHING");
    exec("INSERT INTO customer VALUES ('" + N + "','Other') ON CONFLICT DO NOTHING");
    assertEquals(
        "23503",
        assertThrows(SQLException.class, () -> exec(appt(A, N, V, D, S, T, B, START, END)))
            .getSQLState());
    assertEquals(
        "23503",
        assertThrows(SQLException.class, () -> exec(appt(A, C, V, D, S, X, B, START, END)))
            .getSQLState());
    assertEquals(
        "23503",
        assertThrows(SQLException.class, () -> exec(appt(A, C, V, D, S, T, X, START, END)))
            .getSQLState());
    assertEquals(
        "23503",
        assertThrows(SQLException.class, () -> exec(appt(A, C, V, D, N, T, B, START, END)))
            .getSQLState());
    assertThrows(
        SQLException.class,
        () -> exec("INSERT INTO service_type VALUES ('" + N + "','bad',60,'" + N + "')"));
  }

  @Test
  void rejectsInvalidDurationsAndPeriods() {
    for (int duration : new int[] {0, -1})
      assertThrows(
          SQLException.class,
          () ->
              exec(
                  "INSERT INTO service_type VALUES ('"
                      + N
                      + "','bad',"
                      + duration
                      + ",'77777777-7777-4777-8777-777777777777')"));
    assertEquals(
        "23514",
        assertThrows(SQLException.class, () -> exec(appt(A, C, V, D, S, T, B, START, START)))
            .getSQLState());
    assertEquals(
        "23514",
        assertThrows(SQLException.class, () -> exec(appt(A, C, V, D, S, T, B, END, START)))
            .getSQLState());
  }

  @Test
  void overlapsAndAdjacentPeriods() throws Exception {
    exec("INSERT INTO technician VALUES ('" + X + "','" + D + "','Other') ON CONFLICT DO NOTHING");
    exec("INSERT INTO service_bay VALUES ('" + X + "','" + D + "','Other') ON CONFLICT DO NOTHING");
    exec(appt(A, C, V, D, S, T, B, START, END));
    assertEquals(
        "23P01",
        assertThrows(
                SQLException.class,
                () -> exec(appt(N, C, V, D, S, T, X, "2030-01-01 09:30+00", "2030-01-01 10:30+00")))
            .getSQLState());
    assertEquals(
        "23P01",
        assertThrows(
                SQLException.class,
                () -> exec(appt(N, C, V, D, S, X, B, "2030-01-01 09:30+00", "2030-01-01 10:30+00")))
            .getSQLState());
    exec(appt(N, C, V, D, S, T, B, END, "2030-01-01 11:00+00"));
  }
}
