package com.bitcoinwatch.user.persistence;

import com.bitcoinwatch.user.domain.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
}
