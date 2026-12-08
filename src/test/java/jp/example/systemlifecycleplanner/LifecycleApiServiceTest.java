package jp.example.systemlifecycleplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class LifecycleApiServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final LifecycleApiService service = new LifecycleApiService(mapper, null, url -> "");

    @Test
    void findsProductsByLabelSlugAndAlias() {
        var root = mapper.readTree("""
                {"result":[{"name":"postgresql","label":"PostgreSQL","aliases":["pg"]},
                           {"name":"amazon-linux","label":"Amazon Linux","aliases":[]}]}
                """);
        assertEquals("postgresql", service.findProducts(root, "pg").getFirst().slug());
        assertEquals("amazon-linux", service.findProducts(root, "amazon").getFirst().slug());
    }

    @Test
    void choosesEolThenSupportEndAndHandlesMissingDates() {
        var root = mapper.readTree("""
                {"result":{"name":"example","label":"Example","releases":[
                  {"name":"1","eolFrom":"2030-01-01","eoasFrom":"2028-01-01"},
                  {"name":"2","eolFrom":null,"eoasFrom":"2029-01-01"},
                  {"name":"3","eolFrom":null,"eoasFrom":null}]}}
                """);
        LifecycleDetail detail = service.parseProduct(root, "example", Instant.parse("2026-12-08T00:00:00Z"));
        assertEquals(LocalDate.of(2030, 1, 1), detail.cycles().get(0).deadline());
        assertEquals("EOL日", detail.cycles().get(0).basis());
        assertEquals(LocalDate.of(2029, 1, 1), detail.cycles().get(1).deadline());
        assertEquals("サポート終了日", detail.cycles().get(1).basis());
        assertNull(detail.cycles().get(2).deadline());
        assertEquals("https://endoflife.date/api/v1/products/example/", detail.sourceUrl());
        assertEquals("2026-12-08T00:00:00Z", detail.fetchedAt());
    }
}
