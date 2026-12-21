package com.bitcoinwatch.security;

import java.util.Collection;
import java.util.List;

import com.bitcoinwatch.user.domain.AccountStatus;
import com.bitcoinwatch.user.domain.UserAccount;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public final class AppUserPrincipal implements UserDetails, CredentialsContainer {

    private final Long id;
    private final String username;
    private String password;
    private final String displayName;
    private final String role;
    private final AccountStatus status;

    private AppUserPrincipal(UserAccount account) {
        this.id = account.getId();
        this.username = account.getUsername();
        this.password = account.getPasswordHash();
        this.displayName = account.getDisplayName();
        this.role = account.getRole().name();
        this.status = account.getStatus();
    }

    public static AppUserPrincipal from(UserAccount account) {
        return new AppUserPrincipal(account);
    }

    public Long getId() { return id; }
    public String getDisplayName() { return displayName; }
    public String getRole() { return role; }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Override
    public String getPassword() { return password; }

    @Override
    public String getUsername() { return username; }

    @Override
    public boolean isAccountNonLocked() { return status != AccountStatus.LOCKED; }

    @Override
    public boolean isEnabled() { return status == AccountStatus.ACTIVE; }

    @Override
    public void eraseCredentials() { password = null; }

    @Override
    public String toString() {
        return "AppUserPrincipal{id=" + id + ", username='" + username + "', role='" + role + "'}";
    }
}
