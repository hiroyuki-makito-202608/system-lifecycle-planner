package jp.example.systemlifecycleplanner;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/lifecycle")
class LifecycleApiController {
    private final LifecycleApiService service;

    LifecycleApiController(LifecycleApiService service) { this.service = service; }

    @GetMapping("/products")
    List<LifecycleProduct> products(@RequestParam(defaultValue = "") String q) { return service.search(q); }

    @GetMapping("/products/{slug}")
    LifecycleDetail product(@PathVariable String slug) { return service.product(slug); }

    @PostMapping("/products/{slug}/refresh")
    LifecycleDetail refresh(@PathVariable String slug) { return service.refresh(slug); }
}

@Service
class LifecycleApiService {
    static final String SOURCE = "https://endoflife.date/api/v1/products/";
    private static final Duration FRESHNESS = Duration.ofHours(24);
    private final ObjectMapper mapper;
    private final JdbcTemplate jdbc;
    private final LifecycleRemoteClient remote;
    private final JsonNode fixedData;

    LifecycleApiService(ObjectMapper mapper, JdbcTemplate jdbc, LifecycleRemoteClient remote) {
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.remote = remote;
        try (InputStream input = getClass().getResourceAsStream("/lifecycle-fallback.json")) {
            if (input == null) throw new IllegalStateException("固定代替データが見つかりません。");
            this.fixedData = mapper.readTree(input);
        } catch (IOException exception) {
            throw new IllegalStateException("固定代替データを読み込めません。", exception);
        }
    }

    List<LifecycleProduct> search(String query) {
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() < 2) return List.of();
        if (normalized.length() > 100) throw new InvalidInputException("検索語は100文字以内で入力してください。");
        try { return findProducts(mapper.readTree(remote.fetch(SOURCE)), normalized); }
        catch (Exception exception) { throw unavailable(exception); }
    }

    List<LifecycleProduct> findProducts(JsonNode root, String normalized) {
        JsonNode result = root.path("result");
        List<LifecycleProduct> matches = new ArrayList<>();
        for (JsonNode node : result) {
            String slug = node.path("name").asText("");
            String label = node.path("label").asText(slug);
            if (contains(slug, normalized) || contains(label, normalized) || aliasesContain(node.path("aliases"), normalized))
                matches.add(new LifecycleProduct(slug, label));
        }
        matches.sort(Comparator.comparing(LifecycleProduct::label, String.CASE_INSENSITIVE_ORDER));
        return matches.stream().limit(30).toList();
    }

    LifecycleDetail product(String slug) {
        return loadProduct(slug, false);
    }

    LifecycleDetail refresh(String slug) {
        return loadProduct(slug, true);
    }

    private LifecycleDetail loadProduct(String slug, boolean force) {
        if (slug == null || !slug.matches("[a-z0-9-]{1,200}")) throw new InvalidInputException("製品slugが正しくありません。");
        List<CachedProduct> rows = jdbc.query("SELECT response_body::text AS body, fetched_at FROM lifecycle_api_cache WHERE product_slug = ?",
                (rs, row) -> new CachedProduct(rs.getString("body"), rs.getObject("fetched_at", OffsetDateTime.class).toInstant()), slug);
        CachedProduct cached = rows.isEmpty() ? null : rows.getFirst();
        Instant now = Instant.now();
        if (!force && cached != null && cached.fetchedAt().plus(FRESHNESS).isAfter(now))
            return parseProduct(mapper.readTree(cached.body()), slug, cached.fetchedAt()).withState("CACHED", null, null);
        String body;
        LifecycleDetail detail;
        try {
            body = remote.fetch(SOURCE + slug + "/");
            detail = parseProduct(mapper.readTree(body), slug, now);
        } catch (Exception exception) {
            String reason = failureReason(exception);
            if (cached != null)
                return parseProduct(mapper.readTree(cached.body()), slug, cached.fetchedAt()).withState("STALE", reason, null);
            JsonNode fixed = fixedData.path(slug);
            if (!fixed.isMissingNode()) {
                LifecycleDetail fixedDetail = parseProduct(fixed.path("response"), slug, Instant.parse(fixed.path("checkedAt").asText()));
                return new LifecycleDetail(fixedDetail.slug(), fixedDetail.label(), fixedDetail.cycles(), fixed.path("sourceUrl").asText(),
                        null, "FIXED", reason, fixed.path("checkedAt").asText());
            }
            throw unavailable(exception);
        }
        jdbc.update("INSERT INTO lifecycle_api_cache (product_slug, response_body, fetched_at) VALUES (?, ?::jsonb, ?) "
                + "ON CONFLICT (product_slug) DO UPDATE SET response_body = EXCLUDED.response_body, fetched_at = EXCLUDED.fetched_at",
                slug, body, OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC));
        return detail.withState("LIVE", null, null);
    }

    LifecycleDetail parseProduct(JsonNode root, String slug, Instant fetchedAt) {
        JsonNode result = root.path("result");
        if (!result.isObject() || result.path("name").isMissingNode())
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "製品情報の形式を確認できませんでした。");
        List<LifecycleCycle> cycles = new ArrayList<>();
        for (JsonNode node : result.path("releases"))
            cycles.add(new LifecycleCycle(node.path("name").asText(), date(node.path("eolFrom")), date(node.path("eoasFrom"))));
        return new LifecycleDetail(result.path("name").asText(), result.path("label").asText(), cycles,
                SOURCE + slug + "/", fetchedAt.toString(), "LIVE", null, null);
    }

    private ResponseStatusException unavailable(Exception exception) {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, failureReason(exception), exception);
    }

    private String failureReason(Exception exception) {
        if (exception instanceof java.net.http.HttpTimeoutException || exception instanceof java.net.SocketTimeoutException)
            return "外部APIが時間内に応答しませんでした。";
        if (exception instanceof ResponseStatusException status) return status.getReason();
        return "外部APIから情報を取得できませんでした。";
    }

    static LocalDate date(JsonNode node) {
        if (!node.isTextual()) return null;
        try { return LocalDate.parse(node.asText()); }
        catch (RuntimeException exception) { return null; }
    }

    private boolean contains(String value, String query) { return value.toLowerCase(Locale.ROOT).contains(query); }
    private boolean aliasesContain(JsonNode aliases, String query) {
        for (JsonNode alias : aliases) if (contains(alias.asText(), query)) return true;
        return false;
    }
}

@FunctionalInterface
interface LifecycleRemoteClient { String fetch(String url) throws Exception; }

@Component
class HttpLifecycleRemoteClient implements LifecycleRemoteClient {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

    @Override
    public String fetch(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8))
                .header("Accept", "application/json").GET().build();
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200)
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "外部APIが応答しませんでした（HTTP " + response.statusCode() + "）。");
            return response.body();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("外部APIへの接続が中断されました。", exception);
        }
    }
}

record CachedProduct(String body, Instant fetchedAt) {}

record LifecycleProduct(String slug, String label) {}
record LifecycleCycle(String name, LocalDate eol, LocalDate supportEnd) {
    LocalDate deadline() { return eol != null ? eol : supportEnd; }
    String basis() { return eol != null ? "EOL日" : supportEnd != null ? "サポート終了日" : null; }
}
record LifecycleDetail(String slug, String label, List<LifecycleCycle> cycles, String sourceUrl, String fetchedAt,
                       String state, String failureReason, String checkedAt) {
    LifecycleDetail withState(String state, String reason, String checkedAt) {
        return new LifecycleDetail(slug, label, cycles, sourceUrl, fetchedAt, state, reason, checkedAt);
    }
}
