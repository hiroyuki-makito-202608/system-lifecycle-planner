package jp.example.systemlifecycleplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class PlanDataServiceTest {
    @Autowired private SystemDataService systems;
    @Autowired private PlanDataService plans;

    private Long component() {
        Long systemId = systems.createSystem(new SystemRequest("Plan test " + UUID.randomUUID(), 12)).id();
        return systems.createComponent(systemId, new ComponentRequest("Database", null, null, null, null, null, null)).id();
    }

    private WorkItemRequest work(String name, String status, LocalDate completedAt) {
        return new WorkItemRequest(name, LocalDate.of(2027, 1, 10), LocalDate.of(2027, 1, 12), status, "UNCONFIRMED", completedAt);
    }

    @Test
    void createsFourChecksAndSavesTheirStates() {
        Long componentId = component();
        assertNull(plans.getForComponent(componentId));
        PlanResponse created = plans.create(componentId);
        assertEquals(4, created.checklist().size());
        assertEquals("未計画", created.status());
        assertThrows(DuplicateNameException.class, () -> plans.create(componentId));
        PlanResponse saved = plans.saveChecklist(componentId, Map.of("OPERATIONAL_TEST", true,
                "RELEASE_PREPARATION", false, "RELEASE_DECISION", false, "RELEASE", true));
        assertEquals(2, saved.checklist().stream().filter(CheckItemResponse::completed).count());
        assertEquals(2, plans.getForComponent(componentId).checklist().stream().filter(CheckItemResponse::completed).count());
        assertThrows(InvalidInputException.class, () -> plans.saveChecklist(componentId, Map.of("RELEASE", true)));
    }

    @Test
    void derivesStatusFromActiveWorkOnly() {
        Long componentId = component();
        plans.create(componentId);
        assertEquals("未計画", plans.addWork(componentId, work("延期", "POSTPONED", null)).status());
        assertEquals("未計画", plans.addWork(componentId, work("中止", "CANCELLED", null)).status());
        PlanResponse tentative = plans.addWork(componentId, work("仮予定", "TENTATIVE", null));
        assertEquals("計画中", tentative.status());
        PlanResponse confirmed = plans.addWork(componentId, work("確定予定", "CONFIRMED", null));
        assertEquals("対応中", confirmed.status());
        Long confirmedId = confirmed.workItems().stream().filter(item -> item.name().equals("確定予定")).findFirst().orElseThrow().id();
        plans.updateWork(confirmedId, work("完了", "COMPLETED", LocalDate.of(2027, 1, 13)));
        assertEquals("計画中", plans.getForComponent(componentId).status());
        Long tentativeId = tentative.workItems().stream().filter(item -> item.name().equals("仮予定")).findFirst().orElseThrow().id();
        assertEquals("完了", plans.updateWork(tentativeId, work("完了2", "COMPLETED", LocalDate.of(2027, 1, 14))).status());
        assertEquals("完了", systems.getComponent(componentId).plan().status());
    }

    @Test
    void validatesDatesAndBlocksPlanDeletionWhileWorkExists() {
        Long componentId = component();
        plans.create(componentId);
        assertThrows(InvalidInputException.class, () -> plans.addWork(componentId,
                new WorkItemRequest("bad", LocalDate.of(2027, 1, 12), LocalDate.of(2027, 1, 10), "TENTATIVE", "NO", null)));
        assertThrows(InvalidInputException.class, () -> plans.addWork(componentId, work("bad", "COMPLETED", null)));
        PlanResponse saved = plans.addWork(componentId, work("valid", "CONFIRMED", null));
        assertThrows(DeleteBlockedException.class, () -> plans.delete(componentId));
        plans.deleteWork(saved.workItems().getFirst().id());
        plans.delete(componentId);
        assertNull(plans.getForComponent(componentId));
    }
}
