package jp.example.systemlifecycleplanner;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "systems")
class ManagedSystemEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 200)
    private String name;

    @Column(name = "alert_lead_months", nullable = false)
    private Integer alertLeadMonths = 12;

    protected ManagedSystemEntity() {}

    ManagedSystemEntity(String name, Integer alertLeadMonths) {
        this.name = name;
        this.alertLeadMonths = alertLeadMonths;
    }

    Long getId() { return id; }
    String getName() { return name; }
    Integer getAlertLeadMonths() { return alertLeadMonths; }

    void update(String name, Integer alertLeadMonths) {
        this.name = name;
        this.alertLeadMonths = alertLeadMonths;
    }
}
