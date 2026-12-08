package jp.example.systemlifecycleplanner;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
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
}

@Service
class LifecycleApiService {
    static final String SOURCE = "https://endoflife.date/api/v1/products/";
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final ObjectMapper mapper;

    LifecycleApiService(ObjectMapper mapper) { this.mapper = mapper; }

    List<LifecycleProduct> search(String query) {
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() < 2) return List.of();
        if (normalized.length() > 100) throw new InvalidInputException("検索語は100文字以内で入力してください。");
        return findProducts(fetch(SOURCE), normalized);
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
        if (slug == null || !slug.matches("[a-z0-9-]{1,200}")) throw new InvalidInputException("製品slugが正しくありません。");
        return parseProduct(fetch(SOURCE + slug + "/"), slug, Instant.now());
    }

    LifecycleDetail parseProduct(JsonNode root, String slug, Instant fetchedAt) {
        JsonNode result = root.path("result");
        if (!result.isObject() || result.path("name").isMissingNode())
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "製品情報の形式を確認できませんでした。");
        List<LifecycleCycle> cycles = new ArrayList<>();
        for (JsonNode node : result.path("releases"))
            cycles.add(new LifecycleCycle(node.path("name").asText(), date(node.path("eolFrom")), date(node.path("eoasFrom"))));
        return new LifecycleDetail(result.path("name").asText(), result.path("label").asText(), cycles,
                SOURCE + slug + "/", fetchedAt.toString());
    }

    private JsonNode fetch(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/json").GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200)
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "外部APIが応答しませんでした（HTTP " + response.statusCode() + "）。");
            return mapper.readTree(response.body());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "外部APIへの接続が中断されました。", exception);
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "外部APIから情報を取得できませんでした。", exception);
        }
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

record LifecycleProduct(String slug, String label) {}
record LifecycleCycle(String name, LocalDate eol, LocalDate supportEnd) {
    LocalDate deadline() { return eol != null ? eol : supportEnd; }
    String basis() { return eol != null ? "EOL日" : supportEnd != null ? "サポート終了日" : null; }
}
record LifecycleDetail(String slug, String label, List<LifecycleCycle> cycles, String sourceUrl, String fetchedAt) {}
