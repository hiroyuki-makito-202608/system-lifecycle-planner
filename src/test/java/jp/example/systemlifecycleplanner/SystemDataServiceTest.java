package jp.example.systemlifecycleplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class SystemDataServiceTest {
    @Autowired
    private SystemDataService service;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlanDataService plans;

    @Test
    void createsReadsAndUpdatesSystemAndComponentInDatabase() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SystemResponse createdSystem = service.createSystem(new SystemRequest("Issue1 system " + suffix, null));
        assertEquals(12, createdSystem.alertLeadMonths());
        assertNotNull(createdSystem.id());

        ComponentResponse createdComponent = service.createComponent(createdSystem.id(),
                new ComponentRequest("Database " + suffix, "postgresql", "18", "18.7",
                        LocalDate.of(2030, 11, 14), "vendor lifecycle page", LocalDate.of(2026, 12, 8)));
        assertNotNull(createdComponent.id());
        assertEquals(createdSystem.id(), createdComponent.systemId());

        SystemResponse reloaded = service.getSystem(createdSystem.id());
        assertEquals("Issue1 system " + suffix, reloaded.name());
        assertEquals(1, reloaded.components().size());
        assertEquals("Database " + suffix, reloaded.components().getFirst().name());
        assertEquals(LocalDate.of(2030, 11, 14), reloaded.components().getFirst().manualDeadline());

        service.updateSystem(createdSystem.id(), new SystemRequest("Updated system " + suffix, 6));
        service.updateComponent(createdComponent.id(), new ComponentRequest("Updated database " + suffix,
                "postgresql", "18", "18.8", null, null, null));
        SystemResponse updated = service.getSystem(createdSystem.id());
        assertEquals("Updated system " + suffix, updated.name());
        assertEquals(6, updated.alertLeadMonths());
        assertEquals("Updated database " + suffix, updated.components().getFirst().name());
        assertEquals("18.8", updated.components().getFirst().installedVersion());
    }

    @Test
    void rejectsBlankNamesDuplicateNamesAndIncompleteProductMapping() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        assertThrows(InvalidInputException.class, () -> service.createSystem(new SystemRequest("   ", 12)));

        SystemResponse system = service.createSystem(new SystemRequest("Unique " + suffix, 12));
        assertThrows(DuplicateNameException.class,
                () -> service.createSystem(new SystemRequest("Unique " + suffix, 12)));
        assertThrows(InvalidInputException.class, () -> service.createComponent(system.id(),
                new ComponentRequest("   ", null, null, null, null, null, null)));

        service.createComponent(system.id(), new ComponentRequest("Same component " + suffix, null, null,
                null, null, null, null));
        assertThrows(DuplicateNameException.class, () -> service.createComponent(system.id(),
                new ComponentRequest("Same component " + suffix, null, null, null, null, null, null)));
        InvalidInputException incompleteMapping = assertThrows(InvalidInputException.class,
                () -> service.createComponent(system.id(),
                        new ComponentRequest("Incomplete mapping " + suffix, "postgresql", null, null, null, null, null)));
        assertEquals("バージョン情報を参照する場合は、参照対象と対象バージョン系列を両方指定してください。参照しない場合は、参照対象の選択を解除してください。",
                incompleteMapping.getMessage());
    }

    @Test
    void includesDependencySystemWorkItemsInSystemResponse() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SystemResponse source = service.createSystem(new SystemRequest("Calendar source " + suffix, 12));
        SystemResponse dependency = service.createSystem(new SystemRequest("Calendar dependency " + suffix, 12));
        ComponentResponse sourceComponent = service.createComponent(source.id(),
                new ComponentRequest("Source component", null, null, null, null, null, null));
        ComponentResponse dependencyComponent = service.createComponent(dependency.id(),
                new ComponentRequest("Dependency component", null, null, null, null, null, null));
        service.addSystemDependency(source.id(), dependency.id());
        plans.create(sourceComponent.id());
        plans.create(dependencyComponent.id());
        plans.addWork(sourceComponent.id(), new WorkItemRequest("source work", LocalDate.of(2027, 1, 11),
                LocalDate.of(2027, 1, 15), "TENTATIVE", "UNCONFIRMED", null));
        plans.addWork(dependencyComponent.id(), new WorkItemRequest("dependency downtime", LocalDate.of(2027, 1, 15),
                LocalDate.of(2027, 1, 18), "CONFIRMED", "YES", null));
        plans.addWork(dependencyComponent.id(), new WorkItemRequest("cancelled downtime", LocalDate.of(2027, 1, 19),
                LocalDate.of(2027, 1, 20), "CANCELLED", "YES", null));

        SystemResponse response = service.getSystem(source.id());
        assertEquals(2, response.dependencySchedules().size());
        assertEquals("dependency downtime", response.dependencySchedules().getFirst().workName());
        assertEquals("YES", response.dependencySchedules().getFirst().downtimeStatus());
        assertEquals("CANCELLED", response.dependencySchedules().getLast().status());
    }

    @Test
    void findsDirectAndIndirectPatchImpactsAndStopsAtCircularDependencies() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SystemResponse source = service.createSystem(new SystemRequest("Patch source " + suffix, 12));
        SystemResponse middle = service.createSystem(new SystemRequest("Patch middle " + suffix, 12));
        SystemResponse outer = service.createSystem(new SystemRequest("Patch outer " + suffix, 12));
        ComponentResponse target = service.createComponent(source.id(),
                new ComponentRequest("Patched database", null, null, null, null, null, null));
        ComponentResponse direct = service.createComponent(source.id(),
                new ComponentRequest("Direct dependent", null, null, null, null, null, null));
        ComponentResponse middleComponent = service.createComponent(middle.id(),
                new ComponentRequest("Middle application", null, null, null, null, null, null));
        ComponentResponse outerComponent = service.createComponent(outer.id(),
                new ComponentRequest("Outer application", null, null, null, null, null, null));

        service.addComponentDependency(direct.id(), target.id());
        service.addComponentDependency(target.id(), direct.id());
        service.addSystemDependency(middle.id(), source.id());
        service.addSystemDependency(outer.id(), middle.id());
        service.addSystemDependency(source.id(), outer.id());
        plans.create(direct.id());
        plans.addWork(direct.id(), new WorkItemRequest("direct maintenance", LocalDate.of(2027, 5, 2),
                LocalDate.of(2027, 5, 2), "TENTATIVE", "UNCONFIRMED", null));
        plans.create(outerComponent.id());
        plans.addWork(outerComponent.id(), new WorkItemRequest("outer release", LocalDate.of(2027, 6, 3),
                LocalDate.of(2027, 6, 4), "CONFIRMED", "NO", null));

        PlanResponse directPlanBefore = plans.getForComponent(direct.id());
        PlanResponse outerPlanBefore = plans.getForComponent(outerComponent.id());
        PatchImpactResponse result = service.getPatchImpact(target.id());
        PlanResponse directPlanAfter = plans.getForComponent(direct.id());
        PlanResponse outerPlanAfter = plans.getForComponent(outerComponent.id());

        assertEquals(target.id(), result.targetComponentId());
        assertEquals("Patched database", result.targetComponentName());
        assertEquals(3, result.systems().size());
        assertEquals(3, result.components().size());
        assertFalse(result.components().stream().anyMatch(component -> component.componentId().equals(target.id())));
        assertEquals(List.of("direct maintenance", "outer release"),
                result.workItems().stream().map(ImpactWorkResponse::workName).toList());
        assertTrue(result.systems().stream().anyMatch(system -> system.systemId().equals(outer.id())));
        assertTrue(result.systems().stream().anyMatch(system -> system.systemId().equals(outer.id())
                && system.path().contains("Patch source") && system.path().contains("Patch outer")));
        assertEquals(directPlanBefore, directPlanAfter);
        assertEquals(outerPlanBefore, outerPlanAfter);
    }

    @Test
    void databaseRejectsSystemSelfDependency() {
        SystemResponse system = service.createSystem(new SystemRequest("Self dependency system "
                + UUID.randomUUID().toString().substring(0, 8), 12));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO system_dependencies (system_id, depends_on_system_id) VALUES (?, ?)",
                system.id(), system.id()));
    }

    @Test
    void databaseRejectsComponentSelfDependency() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SystemResponse system = service.createSystem(new SystemRequest("Self dependency system " + suffix, 12));
        ComponentResponse component = service.createComponent(system.id(),
                new ComponentRequest("Self dependency component " + suffix, null, null, null, null, null, null));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO component_dependencies (system_id, component_id, depends_on_component_id) VALUES (?, ?, ?)",
                system.id(), component.id(), component.id()));
    }

    @Test
    void savesMemoAndDistinctSystemAndComponentDependencies() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SystemResponse sourceSystem = service.createSystem(new SystemRequest("Source " + suffix, 12));
        SystemResponse targetSystem = service.createSystem(new SystemRequest("Target " + suffix, 12));
        ComponentResponse source = service.createComponent(sourceSystem.id(),
                new ComponentRequest("App " + suffix, null, null, null, null, null, null, "運用メモ"));
        ComponentResponse target = service.createComponent(sourceSystem.id(),
                new ComponentRequest("DB " + suffix, null, null, null, null, null, null));
        ComponentResponse crossSystemTarget = service.createComponent(targetSystem.id(),
                new ComponentRequest("Shared service " + suffix, null, null, null, null, null, null));

        service.addSystemDependency(sourceSystem.id(), targetSystem.id());
        service.addComponentDependency(source.id(), target.id());

        assertThrows(DuplicateNameException.class, () -> service.addSystemDependency(sourceSystem.id(), targetSystem.id()));
        assertThrows(DuplicateNameException.class, () -> service.addComponentDependency(source.id(), target.id()));

        assertEquals(targetSystem.id(), service.getSystem(sourceSystem.id()).dependencies().getFirst().id());
        assertEquals(target.id(), service.getComponent(source.id()).dependencies().getFirst().id());
        assertEquals("運用メモ", service.getComponent(source.id()).memo());
        assertThrows(InvalidInputException.class, () -> service.addSystemDependency(sourceSystem.id(), sourceSystem.id()));
        assertThrows(InvalidInputException.class, () -> service.addComponentDependency(source.id(), source.id()));
        assertThrows(InvalidInputException.class, () -> service.addComponentDependency(source.id(), crossSystemTarget.id()));
        assertThrows(InvalidInputException.class, () -> service.updateComponent(source.id(),
                new ComponentRequest("App " + suffix, null, null, null, null, null, null, "x".repeat(2001))));

        service.removeComponentDependency(source.id(), target.id());
        service.removeSystemDependency(sourceSystem.id(), targetSystem.id());
        assertEquals(0, service.getComponent(source.id()).dependencies().size());
        assertEquals(0, service.getSystem(sourceSystem.id()).dependencies().size());
    }

    @Test
    void blocksDeletionWhileReferencesRemainAndAllowsUnreferencedRecords() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SystemResponse system = service.createSystem(new SystemRequest("Delete system " + suffix, 12));
        SystemResponse otherSystem = service.createSystem(new SystemRequest("Other system " + suffix, 12));
        ComponentResponse component = service.createComponent(system.id(),
                new ComponentRequest("Delete component " + suffix, null, null, null, null, null, null));
        ComponentResponse otherComponent = service.createComponent(system.id(),
                new ComponentRequest("Other component " + suffix, null, null, null, null, null, null));

        DeleteBlockedException systemHasComponent = assertThrows(DeleteBlockedException.class,
                () -> service.deleteSystem(system.id()));
        org.junit.jupiter.api.Assertions.assertTrue(systemHasComponent.getMessage().contains("構成要素"));
        jdbcTemplate.update("INSERT INTO system_dependencies (system_id, depends_on_system_id) VALUES (?, ?)",
                system.id(), otherSystem.id());
        assertThrows(DeleteBlockedException.class, () -> service.deleteSystem(otherSystem.id()));

        jdbcTemplate.update("INSERT INTO component_dependencies (system_id, component_id, depends_on_component_id) VALUES (?, ?, ?)",
                system.id(), component.id(), otherComponent.id());
        assertThrows(DeleteBlockedException.class, () -> service.deleteComponent(component.id()));
        jdbcTemplate.update("DELETE FROM component_dependencies WHERE component_id = ?", component.id());
        jdbcTemplate.update("INSERT INTO response_plans (component_id) VALUES (?)", component.id());
        assertThrows(DeleteBlockedException.class, () -> service.deleteComponent(component.id()));

        jdbcTemplate.update("DELETE FROM response_plans WHERE component_id = ?", component.id());
        assertDoesNotThrow(() -> service.deleteComponent(component.id()));
        jdbcTemplate.update("DELETE FROM components WHERE system_id = ?", system.id());
        jdbcTemplate.update("DELETE FROM system_dependencies WHERE system_id = ? OR depends_on_system_id = ?", system.id(), system.id());
        assertDoesNotThrow(() -> service.deleteSystem(system.id()));
        assertDoesNotThrow(() -> service.deleteSystem(otherSystem.id()));
    }
}
