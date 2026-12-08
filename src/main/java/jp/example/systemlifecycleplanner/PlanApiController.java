package jp.example.systemlifecycleplanner;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class PlanApiController {
    private final PlanDataService service;

    PlanApiController(PlanDataService service) { this.service = service; }

    @GetMapping("/components/{id}/plan")
    PlanResponse get(@PathVariable Long id) { return service.getForComponent(id); }

    @PostMapping("/components/{id}/plan")
    ResponseEntity<PlanResponse> create(@PathVariable Long id) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(id));
    }

    @DeleteMapping("/components/{id}/plan")
    ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/components/{id}/plan/checklist")
    PlanResponse saveChecklist(@PathVariable Long id, @RequestBody Map<String, Boolean> values) {
        return service.saveChecklist(id, values);
    }

    @PostMapping("/components/{id}/plan/work-items")
    ResponseEntity<PlanResponse> addWork(@PathVariable Long id, @RequestBody WorkItemRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.addWork(id, request));
    }

    @PutMapping("/work-items/{id}")
    PlanResponse updateWork(@PathVariable Long id, @RequestBody WorkItemRequest request) {
        return service.updateWork(id, request);
    }

    @DeleteMapping("/work-items/{id}")
    ResponseEntity<Void> deleteWork(@PathVariable Long id) {
        service.deleteWork(id);
        return ResponseEntity.noContent().build();
    }
}

@Service
@Transactional
class PlanDataService {
    static final List<String> CHECK_CODES = List.of("OPERATIONAL_TEST", "RELEASE_PREPARATION", "RELEASE_DECISION", "RELEASE");
    private static final Set<String> STATUSES = Set.of("TENTATIVE", "CONFIRMED", "POSTPONED", "CANCELLED", "COMPLETED");
    private static final Set<String> DOWNTIME = Set.of("UNCONFIRMED", "YES", "NO");
    private final JdbcTemplate jdbc;
    private final ComponentRepository components;

    PlanDataService(JdbcTemplate jdbc, ComponentRepository components) {
        this.jdbc = jdbc;
        this.components = components;
    }

    @Transactional(readOnly = true)
    PlanResponse getForComponent(Long componentId) {
        requireComponent(componentId);
        List<Long> ids = jdbc.queryForList("SELECT id FROM response_plans WHERE component_id = ?", Long.class, componentId);
        return ids.isEmpty() ? null : get(ids.getFirst());
    }

    PlanResponse create(Long componentId) {
        requireComponent(componentId);
        if (getForComponent(componentId) != null) throw new DuplicateNameException("対応計画は既に登録されています。");
        Long id = jdbc.queryForObject("INSERT INTO response_plans (component_id) VALUES (?) RETURNING id", Long.class, componentId);
        for (String code : CHECK_CODES)
            jdbc.update("INSERT INTO plan_check_items (plan_id, item_code) VALUES (?, ?)", id, code);
        return get(id);
    }

    void delete(Long componentId) {
        PlanResponse plan = requirePlan(componentId);
        if (!plan.workItems().isEmpty()) throw new DeleteBlockedException("作業予定が残っています。先に作業予定を削除してください。");
        jdbc.update("DELETE FROM plan_check_items WHERE plan_id = ?", plan.id());
        jdbc.update("DELETE FROM response_plans WHERE id = ?", plan.id());
    }

    PlanResponse saveChecklist(Long componentId, Map<String, Boolean> values) {
        PlanResponse plan = requirePlan(componentId);
        if (values == null || !values.keySet().equals(Set.copyOf(CHECK_CODES)) || values.values().stream().anyMatch(v -> v == null))
            throw new InvalidInputException("チェックリストの4項目を指定してください。");
        for (String code : CHECK_CODES)
            jdbc.update("UPDATE plan_check_items SET completed = ? WHERE plan_id = ? AND item_code = ?", values.get(code), plan.id(), code);
        return get(plan.id());
    }

    PlanResponse addWork(Long componentId, WorkItemRequest request) {
        PlanResponse plan = requirePlan(componentId);
        WorkItemRequest valid = validate(request);
        jdbc.update("INSERT INTO planned_work_items (plan_id, name, start_date, end_date, status, downtime_status, completed_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                plan.id(), valid.name(), valid.startDate(), valid.endDate(), valid.status(), valid.downtimeStatus(), valid.completedAt());
        return get(plan.id());
    }

    PlanResponse updateWork(Long id, WorkItemRequest request) {
        Long planId = workPlanId(id);
        WorkItemRequest valid = validate(request);
        jdbc.update("UPDATE planned_work_items SET name = ?, start_date = ?, end_date = ?, status = ?, downtime_status = ?, completed_at = ? WHERE id = ?",
                valid.name(), valid.startDate(), valid.endDate(), valid.status(), valid.downtimeStatus(), valid.completedAt(), id);
        return get(planId);
    }

    void deleteWork(Long id) {
        workPlanId(id);
        jdbc.update("DELETE FROM planned_work_items WHERE id = ?", id);
    }

    private WorkItemRequest validate(WorkItemRequest request) {
        if (request == null) throw new InvalidInputException("作業予定を入力してください。");
        String name = request.name() == null ? "" : request.name().trim();
        if (name.isEmpty() || name.length() > 200) throw new InvalidInputException("作業名は1～200文字で入力してください。");
        if (request.startDate() == null || request.endDate() == null || request.startDate().isAfter(request.endDate()))
            throw new InvalidInputException("予定期間の開始日と終了日を正しく入力してください。");
        if (!STATUSES.contains(request.status())) throw new InvalidInputException("作業状態を選択してください。");
        if (!DOWNTIME.contains(request.downtimeStatus())) throw new InvalidInputException("停止予定を選択してください。");
        if (("COMPLETED".equals(request.status())) != (request.completedAt() != null))
            throw new InvalidInputException("完了の場合のみ実績日を入力してください。");
        return new WorkItemRequest(name, request.startDate(), request.endDate(), request.status(), request.downtimeStatus(), request.completedAt());
    }

    private void requireComponent(Long id) {
        if (id == null || !components.existsById(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "構成要素が見つかりません。");
    }

    private PlanResponse requirePlan(Long componentId) {
        PlanResponse plan = getForComponent(componentId);
        if (plan == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "対応計画が見つかりません。");
        return plan;
    }

    private Long workPlanId(Long id) {
        List<Long> ids = jdbc.queryForList("SELECT plan_id FROM planned_work_items WHERE id = ?", Long.class, id);
        if (ids.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "作業予定が見つかりません。");
        return ids.getFirst();
    }

    private PlanResponse get(Long id) {
        Long componentId = jdbc.queryForObject("SELECT component_id FROM response_plans WHERE id = ?", Long.class, id);
        List<CheckItemResponse> storedChecks = jdbc.query("SELECT item_code, completed FROM plan_check_items WHERE plan_id = ?",
                (rs, row) -> new CheckItemResponse(rs.getString("item_code"), rs.getBoolean("completed")), id);
        List<CheckItemResponse> checks = CHECK_CODES.stream().map(code -> storedChecks.stream().filter(item -> item.code().equals(code)).findFirst()
                .orElse(new CheckItemResponse(code, false))).toList();
        List<WorkItemResponse> work = jdbc.query("SELECT * FROM planned_work_items WHERE plan_id = ? ORDER BY start_date, id",
                (rs, row) -> new WorkItemResponse(rs.getLong("id"), rs.getString("name"), rs.getObject("start_date", LocalDate.class),
                        rs.getObject("end_date", LocalDate.class), rs.getString("status"), rs.getString("downtime_status"),
                        rs.getObject("completed_at", LocalDate.class)), id);
        List<WorkItemResponse> active = work.stream().filter(item -> !Set.of("POSTPONED", "CANCELLED").contains(item.status())).toList();
        String status = active.isEmpty() ? "未計画" : active.stream().anyMatch(item -> item.status().equals("CONFIRMED")) ? "対応中"
                : active.stream().anyMatch(item -> item.status().equals("TENTATIVE")) ? "計画中" : "完了";
        return new PlanResponse(id, componentId, checks, work, status);
    }
}

record WorkItemRequest(String name, LocalDate startDate, LocalDate endDate, String status, String downtimeStatus, LocalDate completedAt) {}
record WorkItemResponse(Long id, String name, LocalDate startDate, LocalDate endDate, String status, String downtimeStatus, LocalDate completedAt) {}
record CheckItemResponse(String code, boolean completed) {}
record PlanResponse(Long id, Long componentId, List<CheckItemResponse> checklist, List<WorkItemResponse> workItems, String status) {}
