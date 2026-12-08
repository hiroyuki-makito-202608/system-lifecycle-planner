package jp.example.systemlifecycleplanner;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface ComponentRepository extends JpaRepository<ComponentEntity, Long> {
    List<ComponentEntity> findAllBySystem_IdOrderByNameAsc(Long systemId);
    boolean existsBySystem_IdAndName(Long systemId, String name);
    boolean existsBySystem_IdAndNameAndIdNot(Long systemId, String name, Long id);
}
