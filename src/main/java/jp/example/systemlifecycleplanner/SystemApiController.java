package jp.example.systemlifecycleplanner;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class SystemApiController {
    private final SystemDataService service;

    SystemApiController(SystemDataService service) {
        this.service = service;
    }

    @GetMapping("/csrf")
    Map<String, String> csrfToken(CsrfToken token) {
        return Map.of("token", token.getToken());
    }

    @GetMapping("/systems")
    List<SystemResponse> listSystems() {
        return service.listSystems();
    }

    @GetMapping("/systems/{id}")
    SystemResponse getSystem(@PathVariable Long id) {
        return service.getSystem(id);
    }

    @PostMapping("/systems")
    ResponseEntity<SystemResponse> createSystem(@RequestBody SystemRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createSystem(request));
    }

    @PutMapping("/systems/{id}")
    SystemResponse updateSystem(@PathVariable Long id, @RequestBody SystemRequest request) {
        return service.updateSystem(id, request);
    }

    @DeleteMapping("/systems/{id}")
    ResponseEntity<Void> deleteSystem(@PathVariable Long id) {
        service.deleteSystem(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/systems/{systemId}/dependencies")
    ResponseEntity<Void> addSystemDependency(@PathVariable Long systemId, @RequestBody DependencyRequest request) {
        service.addSystemDependency(systemId, request.dependsOnId());
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @DeleteMapping("/systems/{systemId}/dependencies/{dependsOnId}")
    ResponseEntity<Void> removeSystemDependency(@PathVariable Long systemId, @PathVariable Long dependsOnId) {
        service.removeSystemDependency(systemId, dependsOnId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/components/{componentId}/dependencies")
    ResponseEntity<Void> addComponentDependency(@PathVariable Long componentId, @RequestBody DependencyRequest request) {
        service.addComponentDependency(componentId, request.dependsOnId());
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @DeleteMapping("/components/{componentId}/dependencies/{dependsOnId}")
    ResponseEntity<Void> removeComponentDependency(@PathVariable Long componentId, @PathVariable Long dependsOnId) {
        service.removeComponentDependency(componentId, dependsOnId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/systems/{systemId}/components")
    ResponseEntity<ComponentResponse> createComponent(@PathVariable Long systemId,
                                                       @RequestBody ComponentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createComponent(systemId, request));
    }

    @GetMapping("/components/{id}")
    ComponentResponse getComponent(@PathVariable Long id) {
        return service.getComponent(id);
    }

    @GetMapping("/components/{id}/patch-impact")
    PatchImpactResponse getPatchImpact(@PathVariable Long id) {
        return service.getPatchImpact(id);
    }

    @PutMapping("/components/{id}")
    ComponentResponse updateComponent(@PathVariable Long id, @RequestBody ComponentRequest request) {
        return service.updateComponent(id, request);
    }

    @DeleteMapping("/components/{id}")
    ResponseEntity<Void> deleteComponent(@PathVariable Long id) {
        service.deleteComponent(id);
        return ResponseEntity.noContent().build();
    }
}

@Transactional
@org.springframework.stereotype.Service
class SystemDataService {
    private final ManagedSystemRepository systems;
    private final ComponentRepository components;
    private final JdbcTemplate jdbcTemplate;
    private final PlanDataService plans;

    SystemDataService(ManagedSystemRepository systems, ComponentRepository components, JdbcTemplate jdbcTemplate, PlanDataService plans) {
        this.systems = systems;
        this.components = components;
        this.jdbcTemplate = jdbcTemplate;
        this.plans = plans;
    }

    @Transactional(readOnly = true)
    List<SystemResponse> listSystems() {
        return systems.findAll().stream().sorted((a, b) -> a.getName().compareToIgnoreCase(b.getName()))
                .map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    SystemResponse getSystem(Long id) {
        return toResponse(findSystem(id));
    }

    SystemResponse createSystem(SystemRequest request) {
        String name = requiredText(request.name(), "システム名", 200);
        int alertMonths = request.alertLeadMonths() == null ? 12 : request.alertLeadMonths();
        if (alertMonths < 0) throw new InvalidInputException("警告開始期間は0以上で入力してください。");
        if (systems.existsByName(name)) throw new DuplicateNameException("同じシステム名が既に登録されています。");
        return toResponse(systems.save(new ManagedSystemEntity(name, alertMonths)));
    }

    SystemResponse updateSystem(Long id, SystemRequest request) {
        ManagedSystemEntity entity = findSystem(id);
        String name = requiredText(request.name(), "システム名", 200);
        int alertMonths = request.alertLeadMonths() == null ? entity.getAlertLeadMonths() : request.alertLeadMonths();
        if (alertMonths < 0) throw new InvalidInputException("警告開始期間は0以上で入力してください。");
        if (systems.existsByNameAndIdNot(name, id)) throw new DuplicateNameException("同じシステム名が既に登録されています。");
        entity.update(name, alertMonths);
        return toResponse(systems.save(entity));
    }

    ComponentResponse createComponent(Long systemId, ComponentRequest request) {
        ManagedSystemEntity system = findSystem(systemId);
        ComponentValues values = validateComponent(request);
        if (components.existsBySystem_IdAndName(systemId, values.name()))
            throw new DuplicateNameException("このシステムには同じ構成要素名が既に登録されています。");
        ComponentEntity entity = new ComponentEntity(system, values.name(), values.productSlug(), values.releaseCycle(),
                values.installedVersion(), values.manualDeadline(), values.manualSource(), values.manualCheckedAt());
        entity.updateMemo(values.memo());
        return toResponse(components.save(entity));
    }

    @Transactional(readOnly = true)
    ComponentResponse getComponent(Long id) {
        return toResponse(findComponent(id));
    }

    @Transactional(readOnly = true)
    PatchImpactResponse getPatchImpact(Long id) {
        ComponentEntity target = findComponent(id);
        Map<Long, ComponentSummary> componentSummaries = jdbcTemplate.query("""
                SELECT c.id, c.name, c.system_id, s.name AS system_name
                FROM components c JOIN systems s ON s.id = c.system_id
                """, (rs, row) -> new ComponentSummary(rs.getLong("id"), rs.getString("name"),
                rs.getLong("system_id"), rs.getString("system_name"))).stream()
                .collect(java.util.stream.Collectors.toMap(ComponentSummary::id, summary -> summary));
        Map<Long, List<Long>> dependentsByComponent = new HashMap<>();
        jdbcTemplate.query("SELECT component_id, depends_on_component_id FROM component_dependencies",
                rs -> {
                    dependentsByComponent.computeIfAbsent(rs.getLong("depends_on_component_id"), ignored -> new ArrayList<>())
                            .add(rs.getLong("component_id"));
                });
        Map<Long, List<Long>> dependentsBySystem = new HashMap<>();
        jdbcTemplate.query("SELECT system_id, depends_on_system_id FROM system_dependencies",
                rs -> {
                    dependentsBySystem.computeIfAbsent(rs.getLong("depends_on_system_id"), ignored -> new ArrayList<>())
                            .add(rs.getLong("system_id"));
                });
        Map<Long, String> systemNames = systems.findAll().stream()
                .collect(java.util.stream.Collectors.toMap(ManagedSystemEntity::getId, ManagedSystemEntity::getName));

        ArrayDeque<ImpactNode> pending = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        Map<Long, Integer> affectedComponents = new HashMap<>();
        Map<Long, Integer> affectedSystems = new HashMap<>();
        Map<Long, String> componentPaths = new HashMap<>();
        Map<Long, String> systemPaths = new HashMap<>();
        pending.add(new ImpactNode(false, id, 0, componentSummaries.get(id).name()));
        while (!pending.isEmpty()) {
            ImpactNode node = pending.removeFirst();
            String key = (node.system() ? "S" : "C") + node.id();
            if (!visited.add(key)) continue;
            if (node.system()) {
                affectedSystems.put(node.id(), node.distance());
                systemPaths.put(node.id(), node.path());
                jdbcTemplate.query("SELECT id FROM components WHERE system_id = ?", rs -> {
                    Long componentId = rs.getLong("id");
                    if (!componentId.equals(id)) {
                        affectedComponents.merge(componentId, node.distance(), Math::min);
                        componentPaths.putIfAbsent(componentId, node.path() + " → " + componentSummaries.get(componentId).name());
                    }
                    pending.addLast(new ImpactNode(false, componentId, node.distance(),
                            node.path() + " → " + componentSummaries.get(componentId).name()));
                }, node.id());
                for (Long dependentSystem : dependentsBySystem.getOrDefault(node.id(), List.of()))
                    pending.addLast(new ImpactNode(true, dependentSystem, node.distance() + 1,
                            node.path() + " → " + systemNames.get(dependentSystem)));
            } else {
                ComponentSummary component = componentSummaries.get(node.id());
                if (component == null) continue;
                if (!node.id().equals(id)) {
                    affectedComponents.merge(node.id(), node.distance(), Math::min);
                    componentPaths.putIfAbsent(node.id(), node.path());
                }
                for (Long dependentComponent : dependentsByComponent.getOrDefault(node.id(), List.of()))
                    pending.addLast(new ImpactNode(false, dependentComponent, node.distance() + 1,
                            node.path() + " → " + componentSummaries.get(dependentComponent).name()));
                for (Long dependentSystem : dependentsBySystem.getOrDefault(component.systemId(), List.of()))
                    pending.addLast(new ImpactNode(true, dependentSystem, node.distance() + 1,
                            node.path() + " → " + component.systemName() + " → " + systemNames.get(dependentSystem)));
            }
        }

        List<ImpactComponentResponse> components = affectedComponents.entrySet().stream()
                .map(entry -> {
                    ComponentSummary summary = componentSummaries.get(entry.getKey());
                    return new ImpactComponentResponse(summary.id(), summary.name(), summary.systemId(),
                            summary.systemName(), entry.getValue(), componentPaths.get(entry.getKey()));
                })
                .sorted(Comparator.comparing(ImpactComponentResponse::distance)
                        .thenComparing(ImpactComponentResponse::systemName)
                        .thenComparing(ImpactComponentResponse::componentName))
                .toList();
        affectedComponents.forEach((componentId, distance) -> {
            ComponentSummary summary = componentSummaries.get(componentId);
            affectedSystems.merge(summary.systemId(), distance, Math::min);
            systemPaths.putIfAbsent(summary.systemId(), componentPaths.get(componentId));
        });
        List<ImpactSystemResponse> impactedSystems = affectedSystems.entrySet().stream()
                .map(entry -> new ImpactSystemResponse(entry.getKey(), systemNames.get(entry.getKey()),
                        entry.getValue(), systemPaths.get(entry.getKey())))
                .sorted(Comparator.comparing(ImpactSystemResponse::distance).thenComparing(ImpactSystemResponse::systemName))
                .toList();
        List<Long> affectedIds = affectedComponents.keySet().stream().toList();
        List<ImpactWorkResponse> workItems = affectedIds.stream().flatMap(componentId -> {
            ComponentSummary summary = componentSummaries.get(componentId);
            PlanResponse plan = plans.getForComponent(componentId);
            return plan == null ? java.util.stream.Stream.<ImpactWorkResponse>empty() : plan.workItems().stream().map(work ->
                    new ImpactWorkResponse(summary.systemName(), summary.name(), work.id(), work.name(),
                            work.startDate(), work.endDate(), work.status(), work.downtimeStatus()));
        }).sorted(Comparator.comparing(ImpactWorkResponse::startDate).thenComparing(ImpactWorkResponse::systemName)
                .thenComparing(ImpactWorkResponse::componentName)).toList();
        ComponentSummary targetSummary = componentSummaries.get(target.getId());
        return new PatchImpactResponse(target.getId(), targetSummary.name(), impactedSystems, components, workItems);
    }

    ComponentResponse updateComponent(Long id, ComponentRequest request) {
        ComponentEntity entity = findComponent(id);
        ComponentValues values = validateComponent(request);
        Long systemId = entity.getSystem().getId();
        if (components.existsBySystem_IdAndNameAndIdNot(systemId, values.name(), id))
            throw new DuplicateNameException("このシステムには同じ構成要素名が既に登録されています。");
        entity.update(values.name(), values.productSlug(), values.releaseCycle(), values.installedVersion(),
                values.manualDeadline(), values.manualSource(), values.manualCheckedAt());
        entity.updateMemo(values.memo());
        return toResponse(components.save(entity));
    }

    void deleteSystem(Long id) {
        ManagedSystemEntity entity = findSystem(id);
        if (exists("SELECT EXISTS (SELECT 1 FROM components WHERE system_id = ?)", id))
            throw new DeleteBlockedException("このシステムに構成要素が登録されているため削除できません。先に構成要素を削除してください。");
        if (exists("SELECT EXISTS (SELECT 1 FROM system_dependencies WHERE system_id = ? OR depends_on_system_id = ?)", id, id))
            throw new DeleteBlockedException("このシステムを含むシステム間依存関係が残っているため削除できません。先に依存関係を削除してください。");
        systems.delete(entity);
    }

    void deleteComponent(Long id) {
        ComponentEntity entity = findComponent(id);
        if (exists("SELECT EXISTS (SELECT 1 FROM component_dependencies WHERE component_id = ? OR depends_on_component_id = ?)", id, id))
            throw new DeleteBlockedException("この構成要素を含む構成要素間依存関係が残っているため削除できません。先に依存関係を削除してください。");
        if (exists("SELECT EXISTS (SELECT 1 FROM response_plans WHERE component_id = ?)", id))
            throw new DeleteBlockedException("この構成要素の対応計画が残っているため削除できません。先に対応計画を削除してください。");
        components.delete(entity);
    }

    void addSystemDependency(Long systemId, Long dependsOnId) {
        if (dependsOnId == null) throw new InvalidInputException("依存先システムを選択してください。");
        findSystem(systemId);
        findSystem(dependsOnId);
        if (systemId.equals(dependsOnId)) throw new InvalidInputException("システム自身は依存先に指定できません。");
        if (exists("SELECT EXISTS (SELECT 1 FROM system_dependencies WHERE system_id = ? AND depends_on_system_id = ?)", systemId, dependsOnId))
            throw new DuplicateNameException("このシステム間依存は既に登録されています。");
        jdbcTemplate.update("INSERT INTO system_dependencies (system_id, depends_on_system_id) VALUES (?, ?)", systemId, dependsOnId);
    }

    void removeSystemDependency(Long systemId, Long dependsOnId) {
        findSystem(systemId);
        jdbcTemplate.update("DELETE FROM system_dependencies WHERE system_id = ? AND depends_on_system_id = ?", systemId, dependsOnId);
    }

    void addComponentDependency(Long componentId, Long dependsOnId) {
        if (dependsOnId == null) throw new InvalidInputException("依存先構成要素を選択してください。");
        ComponentEntity source = findComponent(componentId);
        ComponentEntity target = findComponent(dependsOnId);
        if (componentId.equals(dependsOnId)) throw new InvalidInputException("構成要素自身は依存先に指定できません。");
        if (!source.getSystem().getId().equals(target.getSystem().getId()))
            throw new InvalidInputException("構成要素間依存は同一システム内に限ります。");
        if (exists("SELECT EXISTS (SELECT 1 FROM component_dependencies WHERE component_id = ? AND depends_on_component_id = ?)", componentId, dependsOnId))
            throw new DuplicateNameException("この構成要素間依存は既に登録されています。");
        jdbcTemplate.update("INSERT INTO component_dependencies (system_id, component_id, depends_on_component_id) VALUES (?, ?, ?)",
                source.getSystem().getId(), componentId, dependsOnId);
    }

    void removeComponentDependency(Long componentId, Long dependsOnId) {
        ComponentEntity source = findComponent(componentId);
        jdbcTemplate.update("DELETE FROM component_dependencies WHERE system_id = ? AND component_id = ? AND depends_on_component_id = ?",
                source.getSystem().getId(), componentId, dependsOnId);
    }

    private boolean exists(String sql, Object... args) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(sql, Boolean.class, args));
    }

    private ManagedSystemEntity findSystem(Long id) {
        return systems.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "システムが見つかりません。"));
    }

    private ComponentEntity findComponent(Long id) {
        return components.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "構成要素が見つかりません。"));
    }

    private SystemResponse toResponse(ManagedSystemEntity entity) {
        List<ComponentResponse> childComponents = components.findAllBySystem_IdOrderByNameAsc(entity.getId())
                .stream().map(this::toResponse).toList();
        List<DependencyResponse> dependencies = jdbcTemplate.query("SELECT s.id, s.name FROM system_dependencies d JOIN systems s ON s.id = d.depends_on_system_id WHERE d.system_id = ? ORDER BY s.name",
                (rs, row) -> new DependencyResponse(rs.getLong("id"), rs.getString("name")), entity.getId());
        List<SystemDependencyScheduleResponse> dependencySchedules = jdbcTemplate.query("""
                SELECT s.id AS system_id, s.name AS system_name, c.id AS component_id, c.name AS component_name,
                       w.id AS work_id, w.name AS work_name, w.start_date, w.end_date, w.status, w.downtime_status
                FROM system_dependencies d
                JOIN systems s ON s.id = d.depends_on_system_id
                JOIN components c ON c.system_id = s.id
                JOIN response_plans p ON p.component_id = c.id
                JOIN planned_work_items w ON w.plan_id = p.id
                WHERE d.system_id = ?
                ORDER BY s.name, c.name, w.start_date, w.id
                """, (rs, row) -> new SystemDependencyScheduleResponse(
                rs.getLong("system_id"), rs.getString("system_name"), rs.getLong("component_id"),
                rs.getString("component_name"), rs.getLong("work_id"), rs.getString("work_name"),
                rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class),
                rs.getString("status"), rs.getString("downtime_status")), entity.getId());
        return new SystemResponse(entity.getId(), entity.getName(), entity.getAlertLeadMonths(), childComponents,
                dependencies, dependencySchedules);
    }

    private ComponentResponse toResponse(ComponentEntity entity) {
        List<DependencyResponse> dependencies = jdbcTemplate.query("SELECT c.id, c.name FROM component_dependencies d JOIN components c ON c.id = d.depends_on_component_id WHERE d.component_id = ? ORDER BY c.name",
                (rs, row) -> new DependencyResponse(rs.getLong("id"), rs.getString("name")), entity.getId());
        return new ComponentResponse(entity.getId(), entity.getSystem().getId(), entity.getSystem().getName(),
                entity.getName(), entity.getProductSlug(), entity.getReleaseCycle(), entity.getInstalledVersion(),
                entity.getManualDeadline(), entity.getManualSource(), entity.getManualCheckedAt(), entity.getMemo(), dependencies,
                plans.getForComponent(entity.getId()));
    }

    private ComponentValues validateComponent(ComponentRequest request) {
        String name = requiredText(request.name(), "構成要素名", 200);
        String slug = optionalText(request.productSlug(), 200, "API製品");
        String cycle = optionalText(request.releaseCycle(), 100, "リリースサイクル");
        if ((slug == null) != (cycle == null))
            throw new InvalidInputException("バージョン情報を参照する場合は、参照対象と対象バージョン系列を両方指定してください。参照しない場合は、参照対象の選択を解除してください。");
        return new ComponentValues(name, slug, cycle,
                optionalText(request.installedVersion(), 100, "導入済みバージョン"), request.manualDeadline(),
                optionalText(request.manualSource(), 500, "情報源"), request.manualCheckedAt(),
                optionalText(request.memo(), 2000, "構成要素メモ") == null ? "" : request.memo().trim());
    }

    private String requiredText(String value, String label, int maxLength) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty()) throw new InvalidInputException(label + "を入力してください。");
        if (normalized.length() > maxLength) throw new InvalidInputException(label + "は" + maxLength + "文字以内で入力してください。");
        return normalized;
    }

    private String optionalText(String value, int maxLength, String label) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim();
        if (normalized.length() > maxLength) throw new InvalidInputException(label + "は" + maxLength + "文字以内で入力してください。");
        return normalized;
    }

    private record ComponentValues(String name, String productSlug, String releaseCycle, String installedVersion,
                                   LocalDate manualDeadline, String manualSource, LocalDate manualCheckedAt, String memo) {}
}

record SystemRequest(String name, Integer alertLeadMonths) {}
record ComponentRequest(String name, String productSlug, String releaseCycle, String installedVersion,
                        LocalDate manualDeadline, String manualSource, LocalDate manualCheckedAt, String memo) {
    ComponentRequest(String name, String productSlug, String releaseCycle, String installedVersion,
                     LocalDate manualDeadline, String manualSource, LocalDate manualCheckedAt) {
        this(name, productSlug, releaseCycle, installedVersion, manualDeadline, manualSource, manualCheckedAt, null);
    }
}
record DependencyRequest(Long dependsOnId) {}
record DependencyResponse(Long id, String name) {}
record PatchImpactResponse(Long targetComponentId, String targetComponentName, List<ImpactSystemResponse> systems,
                           List<ImpactComponentResponse> components, List<ImpactWorkResponse> workItems) {}
record ImpactSystemResponse(Long systemId, String systemName, Integer distance, String path) {}
record ImpactComponentResponse(Long componentId, String componentName, Long systemId, String systemName,
                               Integer distance, String path) {}
record ImpactWorkResponse(String systemName, String componentName, Long workId, String workName,
                          LocalDate startDate, LocalDate endDate, String status, String downtimeStatus) {}
record ComponentSummary(Long id, String name, Long systemId, String systemName) {}
record ImpactNode(boolean system, Long id, int distance, String path) {}
record SystemResponse(Long id, String name, Integer alertLeadMonths, List<ComponentResponse> components,
                      List<DependencyResponse> dependencies,
                      List<SystemDependencyScheduleResponse> dependencySchedules) {}
record SystemDependencyScheduleResponse(Long systemId, String systemName, Long componentId, String componentName,
                                        Long workId, String workName, LocalDate startDate, LocalDate endDate,
                                        String status, String downtimeStatus) {}
record ComponentResponse(Long id, Long systemId, String systemName, String name, String productSlug,
                         String releaseCycle, String installedVersion, LocalDate manualDeadline,
                         String manualSource, LocalDate manualCheckedAt, String memo,
                         List<DependencyResponse> dependencies, PlanResponse plan) {}

class InvalidInputException extends RuntimeException {
    InvalidInputException(String message) { super(message); }
}

class DuplicateNameException extends RuntimeException {
    DuplicateNameException(String message) { super(message); }
}

class DeleteBlockedException extends RuntimeException {
    DeleteBlockedException(String message) { super(message); }
}

@RestControllerAdvice
class ApiExceptionHandler {
    @ExceptionHandler(InvalidInputException.class)
    ResponseEntity<Map<String, String>> invalidInput(InvalidInputException exception) {
        return ResponseEntity.badRequest().body(Map.of("message", exception.getMessage()));
    }

    @ExceptionHandler(DuplicateNameException.class)
    ResponseEntity<Map<String, String>> duplicateName(DuplicateNameException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", exception.getMessage()));
    }

    @ExceptionHandler(DeleteBlockedException.class)
    ResponseEntity<Map<String, String>> deleteBlocked(DeleteBlockedException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", exception.getMessage()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, String>> constraintConflict(DataIntegrityViolationException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "同じ名前が既に登録されているか、関連データの制約に違反しています。"));
    }
}
