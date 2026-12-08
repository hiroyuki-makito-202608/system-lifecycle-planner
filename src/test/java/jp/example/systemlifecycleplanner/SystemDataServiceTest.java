package jp.example.systemlifecycleplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.time.LocalDate;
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
        assertThrows(InvalidInputException.class, () -> service.createComponent(system.id(),
                new ComponentRequest("Incomplete mapping " + suffix, "postgresql", null, null, null, null, null)));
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
