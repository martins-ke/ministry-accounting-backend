
package com.stackteck.ministry.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "account_setup_state")
public class AccountSetupState {

    @Id
    private Long id;

    @Column(name = "setup_completed", nullable = false)
    private boolean setupCompleted;

    @Column(name = "setup_key_hash", nullable = false)
    private String setupKeyHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    protected AccountSetupState() {
    }

    public AccountSetupState(String setupKeyHash) {
        this.id = 1L;
        this.setupCompleted = false;
        this.setupKeyHash = setupKeyHash;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public boolean isSetupCompleted() {
        return setupCompleted;
    }

    public String getSetupKeyHash() {
        return setupKeyHash;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void completeSetup() {
        this.setupCompleted = true;
        this.completedAt = LocalDateTime.now();
        this.setupKeyHash = "INVALIDATED";
    }
}
