package jp.example.systemlifecycleplanner;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDate;

@Entity
@Table(name = "components", uniqueConstraints =
        @UniqueConstraint(name = "uq_components_system_name", columnNames = {"system_id", "name"}))
class ComponentEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "system_id", nullable = false)
    private ManagedSystemEntity system;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "product_slug", length = 200)
    private String productSlug;

    @Column(name = "release_cycle", length = 100)
    private String releaseCycle;

    @Column(name = "installed_version", length = 100)
    private String installedVersion;

    @Column(name = "manual_deadline")
    private LocalDate manualDeadline;

    @Column(name = "manual_source", length = 500)
    private String manualSource;

    @Column(name = "manual_checked_at")
    private LocalDate manualCheckedAt;

    @Column(name = "memo", nullable = false, length = 2000)
    private String memo = "";

    protected ComponentEntity() {}

    ComponentEntity(ManagedSystemEntity system, String name, String productSlug, String releaseCycle,
                    String installedVersion, LocalDate manualDeadline, String manualSource,
                    LocalDate manualCheckedAt) {
        this.system = system;
        update(name, productSlug, releaseCycle, installedVersion, manualDeadline, manualSource, manualCheckedAt);
    }

    Long getId() { return id; }
    ManagedSystemEntity getSystem() { return system; }
    String getName() { return name; }
    String getProductSlug() { return productSlug; }
    String getReleaseCycle() { return releaseCycle; }
    String getInstalledVersion() { return installedVersion; }
    LocalDate getManualDeadline() { return manualDeadline; }
    String getManualSource() { return manualSource; }
    LocalDate getManualCheckedAt() { return manualCheckedAt; }
    String getMemo() { return memo; }

    void update(String name, String productSlug, String releaseCycle, String installedVersion,
                LocalDate manualDeadline, String manualSource, LocalDate manualCheckedAt) {
        this.name = name;
        this.productSlug = productSlug;
        this.releaseCycle = releaseCycle;
        this.installedVersion = installedVersion;
        this.manualDeadline = manualDeadline;
        this.manualSource = manualSource;
        this.manualCheckedAt = manualCheckedAt;
    }

    void updateMemo(String memo) { this.memo = memo; }
}
