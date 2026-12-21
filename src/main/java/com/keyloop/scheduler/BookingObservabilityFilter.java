package com.keyloop.scheduler;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class BookingObservabilityFilter extends OncePerRequestFilter {
  public static final String CORRELATION_ID =
      BookingObservabilityFilter.class.getName() + ".correlationId";
  public static final String OUTCOME = BookingObservabilityFilter.class.getName() + ".outcome";
  private static final Logger LOG = LoggerFactory.getLogger(BookingObservabilityFilter.class);
  private final MeterRegistry metrics;

  public BookingObservabilityFilter(MeterRegistry metrics) {
    this.metrics = metrics;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String correlationId = UUID.randomUUID().toString();
    response.setHeader("X-Correlation-Id", correlationId);
    request.setAttribute(CORRELATION_ID, correlationId);
    boolean booking =
        "POST".equals(request.getMethod())
            && "/api/v1/appointments".equals(request.getRequestURI());
    long started = System.nanoTime();
    boolean completed = false;
    try {
      chain.doFilter(request, response);
      completed = true;
    } finally {
      if (booking) {
        Object recorded = request.getAttribute(OUTCOME);
        String outcome =
            recorded instanceof String value
                ? value
                : (completed && response.getStatus() >= 400 && response.getStatus() < 500
                    ? "invalid_request"
                    : "unexpected_error");
        metrics.counter("scheduler.booking.outcomes", "outcome", outcome).increment();
        LOG.atInfo()
            .addKeyValue("correlationId", correlationId)
            .addKeyValue("outcome", outcome)
            .addKeyValue("durationMs", (System.nanoTime() - started) / 1_000_000)
            .log("booking.completed");
      }
    }
  }
}
