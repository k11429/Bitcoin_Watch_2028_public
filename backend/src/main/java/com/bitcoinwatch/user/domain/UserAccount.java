package com.bitcoinwatch.user.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
public class UserAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(length = 255)
    private String email;

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserRole role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountStatus status;

    @Column(name = "failed_login_count", nullable = false)
    private int failedLoginCount;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UserAccount() {
    }

    public static UserAccount create(
            String username,
            String email,
            String displayName,
            String passwordHash,
            UserRole role,
            boolean mustChangePassword,
            Instant now
    ) {
        UserAccount account = new UserAccount();
        account.username = username;
        account.email = email;
        account.displayName = displayName;
        account.passwordHash = passwordHash;
        account.role = role;
        account.status = AccountStatus.ACTIVE;
        account.failedLoginCount = 0;
        account.mustChangePassword = mustChangePassword;
        account.createdAt = now;
        account.updatedAt = now;
        return account;
    }

    public boolean releaseExpiredLock(Instant now) {
        if (status == AccountStatus.LOCKED && lockedUntil != null && !lockedUntil.isAfter(now)) {
            status = AccountStatus.ACTIVE;
            failedLoginCount = 0;
            lockedUntil = null;
            updatedAt = now;
            return true;
        }
        return false;
    }

    public void recordLoginFailure(int maxAttempts, Instant lockUntil, Instant now) {
        if (status != AccountStatus.ACTIVE) {
            return;
        }
        failedLoginCount++;
        if (failedLoginCount >= maxAttempts) {
            status = AccountStatus.LOCKED;
            lockedUntil = lockUntil;
        }
        updatedAt = now;
    }

    public void recordLoginSuccess(Instant now) {
        failedLoginCount = 0;
        lockedUntil = null;
        lastLoginAt = now;
        updatedAt = now;
    }

    public void changePassword(String encodedPassword, Instant now) {
        passwordHash = encodedPassword;
        mustChangePassword = false;
        updatedAt = now;
    }

    public void changeStatus(AccountStatus newStatus, Instant now) {
        status = newStatus;
        if (newStatus != AccountStatus.LOCKED) {
            lockedUntil = null;
            failedLoginCount = 0;
        }
        updatedAt = now;
    }

    public void unlock(Instant now) {
        status = AccountStatus.ACTIVE;
        lockedUntil = null;
        failedLoginCount = 0;
        updatedAt = now;
    }

    @PreUpdate
    void touchUpdatedAt() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getEmail() { return email; }
    public String getDisplayName() { return displayName; }
    public String getPasswordHash() { return passwordHash; }
    public UserRole getRole() { return role; }
    public AccountStatus getStatus() { return status; }
    public int getFailedLoginCount() { return failedLoginCount; }
    public Instant getLockedUntil() { return lockedUntil; }
    public boolean isMustChangePassword() { return mustChangePassword; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
