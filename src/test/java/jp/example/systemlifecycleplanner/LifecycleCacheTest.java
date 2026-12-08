package jp.example.systemlifecycleplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.http.HttpTimeoutException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Transactional
class LifecycleCacheTest {
    @Autowired private ObjectMapper mapper;
    @Autowired private JdbcTemplate jdbc;

    private String response(String slug) {
        return "{\"result\":{\"name\":\"" + slug + "\",\"label\":\"Test\",\"releases\":["
                + "{\"name\":\"1\",\"eolFrom\":\"2030-01-01\",\"eoasFrom\":\"2028-01-01\"}]}}";
    }

    @Test
    void savesAndReusesFreshResultAndRefreshesOnDemand() {
        String slug = "test-" + UUID.randomUUID();
        AtomicInteger calls = new AtomicInteger();
        LifecycleApiService service = new LifecycleApiService(mapper, jdbc, url -> { calls.incrementAndGet(); return response(slug); });
        assertEquals("LIVE", service.product(slug).state());
        assertEquals("CACHED", service.product(slug).state());
        assertEquals(1, calls.get());
        assertEquals("LIVE", service.refresh(slug).state());
        assertEquals(2, calls.get());
        assertNotNull(jdbc.queryForObject("SELECT fetched_at FROM lifecycle_api_cache WHERE product_slug = ?", OffsetDateTime.class, slug));
    }

    @Test
    void staleCacheSurvivesTimeoutAndKeepsOriginalTimestamp() {
        String slug = "test-" + UUID.randomUUID();
        LifecycleApiService success = new LifecycleApiService(mapper, jdbc, url -> response(slug));
        success.product(slug);
        OffsetDateTime oldTime = OffsetDateTime.now(ZoneOffset.UTC).minusHours(25).truncatedTo(ChronoUnit.MICROS);
        jdbc.update("UPDATE lifecycle_api_cache SET fetched_at = ? WHERE product_slug = ?", oldTime, slug);
        LifecycleApiService timeout = new LifecycleApiService(mapper, jdbc, url -> { throw new HttpTimeoutException("timed out"); });
        LifecycleDetail stale = timeout.product(slug);
        assertEquals("STALE", stale.state());
        assertEquals("外部APIが時間内に応答しませんでした。", stale.failureReason());
        assertEquals("2030-01-01", stale.cycles().getFirst().eol().toString());
        assertEquals(oldTime.toInstant(), jdbc.queryForObject("SELECT fetched_at FROM lifecycle_api_cache WHERE product_slug = ?", OffsetDateTime.class, slug).toInstant());
    }

    @Test
    void usesDatedFixedDataOnlyWithoutSavedResponse() {
        jdbc.update("DELETE FROM lifecycle_api_cache WHERE product_slug = ?", "amazon-linux");
        LifecycleApiService failed = new LifecycleApiService(mapper, jdbc, url -> { throw new HttpTimeoutException("timed out"); });
        LifecycleDetail fixed = failed.product("amazon-linux");
        assertEquals("FIXED", fixed.state());
        assertEquals("2026-12-07T00:08:06Z", fixed.checkedAt());
        assertEquals("2029-06-30", fixed.cycles().getFirst().eol().toString());
        assertThrows(ResponseStatusException.class, () -> failed.product("not-in-fixed-data"));
    }
}
