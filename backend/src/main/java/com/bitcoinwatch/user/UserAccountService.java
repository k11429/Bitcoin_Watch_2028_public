package com.bitcoinwatch.user;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

import com.bitcoinwatch.security.AppUserPrincipal;
import com.bitcoinwatch.security.PasswordPolicy;
import com.bitcoinwatch.security.SecurityProperties;
import com.bitcoinwatch.user.domain.AccountStatus;
import com.bitcoinwatch.user.domain.AuditLog;
import com.bitcoinwatch.user.domain.UserAccount;
import com.bitcoinwatch.user.domain.UserRole;
import com.bitcoinwatch.user.persistence.AuditLogRepository;
import com.bitcoinwatch.user.persistence.UserAccountRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class UserAccountService implements UserDetailsService {

    public record LoginFailureStatus(boolean locked, Instant lockedUntil) {
        static LoginFailureStatus unknown() {
            return new LoginFailureStatus(false, null);
        }
    }

    private final UserAccountRepository users;
    private final AuditLogRepository auditLogs;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final SecurityProperties securityProperties;

    public UserAccountService(
            UserAccountRepository users,
            AuditLogRepository auditLogs,
            PasswordEncoder passwordEncoder,
            PasswordPolicy passwordPolicy,
            SecurityProperties securityProperties
    ) {
        this.users = users;
        this.auditLogs = auditLogs;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicy = passwordPolicy;
        this.securityProperties = securityProperties;
    }

    @Override
    @Transactional
    public UserDetails loadUserByUsername(String rawUsername) throws UsernameNotFoundException {
        String username = normalizeUsername(rawUsername);
        UserAccount account = users.findByUsernameForUpdate(username)
                .orElseThrow(() -> new UsernameNotFoundException("사용자를 찾을 수 없습니다."));
        account.releaseExpiredLock(Instant.now());
        return AppUserPrincipal.from(account);
    }

    @Transactional
    public LoginFailureStatus recordLoginFailure(String rawUsername) {
        String username = normalizeUsername(rawUsername);
        Instant now = Instant.now();
        return users.findByUsernameForUpdate(username).map(account -> {
            account.recordLoginFailure(
                    securityProperties.maxFailedAttempts(),
                    now.plus(securityProperties.lockDuration()),
                    now
            );
            return loginFailureStatus(account);
        }).orElseGet(LoginFailureStatus::unknown);
    }

    @Transactional
    public LoginFailureStatus currentLoginFailureStatus(String rawUsername) {
        Instant now = Instant.now();
        return users.findByUsernameForUpdate(normalizeUsername(rawUsername)).map(account -> {
            account.releaseExpiredLock(now);
            return loginFailureStatus(account);
        }).orElseGet(LoginFailureStatus::unknown);
    }

    @Transactional
    public void recordLoginSuccess(String rawUsername) {
        users.findByUsernameForUpdate(normalizeUsername(rawUsername))
                .ifPresent(account -> account.recordLoginSuccess(Instant.now()));
    }

    @Transactional(readOnly = true)
    public UserAccount getById(Long id) {
        return users.findById(id)
                .orElseThrow(() -> new UsernameNotFoundException("사용자를 찾을 수 없습니다."));
    }

    @Transactional(readOnly = true)
    public List<UserAccount> listUsers() {
        return users.findAllByOrderByCreatedAtAsc();
    }

    @Transactional
    public UserAccount createUser(
            Long actorUserId,
            String rawUsername,
            String email,
            String displayName,
            String rawPassword,
            UserRole role
    ) {
        String username = normalizeUsername(rawUsername);
        validateUsername(username);
        passwordPolicy.validate(rawPassword);
        if (users.existsByUsername(username)) {
            throw new IllegalArgumentException("이미 사용 중인 사용자 이름입니다.");
        }

        UserAccount account = UserAccount.create(
                username,
                normalizeOptional(email),
                requireText(displayName, "표시 이름"),
                passwordEncoder.encode(rawPassword),
                role,
                true,
                Instant.now()
        );
        UserAccount saved = users.save(account);
        auditLogs.save(AuditLog.success(actorUserId, "CREATE_USER", saved.getId(), "role=" + role));
        return saved;
    }

    @Transactional
    public void changeStatus(Long actorUserId, Long targetUserId, AccountStatus status) {
        if (actorUserId.equals(targetUserId) && status != AccountStatus.ACTIVE) {
            throw new IllegalArgumentException("현재 로그인한 관리자 계정은 비활성화하거나 잠글 수 없습니다.");
        }
        UserAccount account = getById(targetUserId);
        account.changeStatus(status, Instant.now());
        auditLogs.save(AuditLog.success(actorUserId, "CHANGE_USER_STATUS", targetUserId, "status=" + status));
    }

    @Transactional
    public void unlock(Long actorUserId, Long targetUserId) {
        UserAccount account = getById(targetUserId);
        account.unlock(Instant.now());
        auditLogs.save(AuditLog.success(actorUserId, "UNLOCK_USER", targetUserId, null));
    }

    @Transactional
    public void changePassword(Long userId, String currentPassword, String newPassword) {
        UserAccount account = getById(userId);
        if (!passwordEncoder.matches(currentPassword, account.getPasswordHash())) {
            throw new IllegalArgumentException("현재 비밀번호가 올바르지 않습니다.");
        }
        passwordPolicy.validate(newPassword);
        if (passwordEncoder.matches(newPassword, account.getPasswordHash())) {
            throw new IllegalArgumentException("새 비밀번호는 현재 비밀번호와 달라야 합니다.");
        }
        account.changePassword(passwordEncoder.encode(newPassword), Instant.now());
        auditLogs.save(AuditLog.success(userId, "CHANGE_OWN_PASSWORD", userId, null));
    }

    @Transactional
    public void bootstrapAdmin() {
        SecurityProperties.BootstrapAdmin bootstrap = securityProperties.bootstrapAdmin();
        boolean hasUsername = bootstrap != null && StringUtils.hasText(bootstrap.username());
        boolean hasPassword = bootstrap != null && StringUtils.hasText(bootstrap.password());
        if (!hasUsername && !hasPassword) {
            return;
        }
        if (!hasUsername || !hasPassword) {
            throw new IllegalStateException("BOOTSTRAP_ADMIN_USERNAME과 BOOTSTRAP_ADMIN_PASSWORD를 함께 설정해야 합니다.");
        }
        if (users.count() > 0) {
            return;
        }
        createUser(null, bootstrap.username(), null, bootstrap.displayName(), bootstrap.password(), UserRole.ADMIN);
    }

    private String normalizeUsername(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeOptional(String value) {
        return StringUtils.hasText(value) ? value.trim().toLowerCase(Locale.ROOT) : null;
    }

    private String requireText(String value, String label) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException(label + "은 필수입니다.");
        }
        return value.trim();
    }

    private void validateUsername(String username) {
        if (!username.matches("[a-z0-9._-]{3,50}")) {
            throw new IllegalArgumentException("사용자 이름은 영문 소문자, 숫자, 점, 밑줄, 하이픈으로 3~50자여야 합니다.");
        }
    }

    private LoginFailureStatus loginFailureStatus(UserAccount account) {
        return account.getStatus() == AccountStatus.LOCKED
                ? new LoginFailureStatus(true, account.getLockedUntil())
                : LoginFailureStatus.unknown();
    }
}
