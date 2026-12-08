package jp.example.systemlifecycleplanner;

import org.springframework.data.jpa.repository.JpaRepository;

interface ManagedSystemRepository extends JpaRepository<ManagedSystemEntity, Long> {
    boolean existsByName(String name);
    boolean existsByNameAndIdNot(String name, Long id);
}
