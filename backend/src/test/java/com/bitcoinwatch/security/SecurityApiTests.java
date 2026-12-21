package com.bitcoinwatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.transaction.Transactional;

import com.bitcoinwatch.user.domain.AccountStatus;
import com.bitcoinwatch.user.domain.UserRole;
import com.bitcoinwatch.user.UserAccountService;
import com.bitcoinwatch.user.persistence.UserAccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
        "app.market-data.enabled=false",
        "app.security.bcrypt-strength=4",
        "app.security.bootstrap-admin.username=testadmin",
        "app.security.bootstrap-admin.password=Test-only-password-123!",
        "app.security.bootstrap-admin.display-name=Test Administrator"
})
@AutoConfigureMockMvc
@Transactional
class SecurityApiTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserAccountRepository users;

    @Autowired
    private UserAccountService userAccountService;

    @Test
    void rejectsUnauthenticatedRequestsWithJson() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void rejectsLoginWithoutCsrf() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .param("username", "testadmin")
                        .param("password", "Test-only-password-123!"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void logsInWithSessionAndReturnsCurrentUser() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String sessionIdBeforeLogin = session.getId();

        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .session(session)
                        .with(csrf())
                        .param("username", "testadmin")
                        .param("password", "Test-only-password-123!"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andReturn();

        MockHttpSession authenticatedSession = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(authenticatedSession).isNotNull();
        assertThat(authenticatedSession.getId()).isNotEqualTo(sessionIdBeforeLogin);

        mockMvc.perform(get("/api/v1/auth/me").session(authenticatedSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("testadmin"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.mustChangePassword").value(true));
    }

    @Test
    void locksAccountAfterConfiguredFailedAttempts() throws Exception {
        for (int attempt = 0; attempt < 4; attempt++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(csrf())
                            .param("username", "testadmin")
                            .param("password", "wrong-password"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("AUTHENTICATION_FAILED"));
        }

        MvcResult locked = mockMvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .param("username", "testadmin")
                        .param("password", "wrong-password"))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"))
                .andExpect(jsonPath("$.message").value("계정이 잠겼습니다. 잠금 해제 시각 이후 다시 시도해 주세요."))
                .andExpect(jsonPath("$.lockedUntil").isNotEmpty())
                .andReturn();
        assertThat(locked.getResponse().getHeader("Retry-After")).isNotBlank();

        var account = users.findByUsername("testadmin").orElseThrow();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.LOCKED);
        assertThat(account.getFailedLoginCount()).isEqualTo(5);
        assertThat(account.getLockedUntil()).isNotNull();

        mockMvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .param("username", "testadmin")
                        .param("password", "Test-only-password-123!"))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"))
                .andExpect(jsonPath("$.lockedUntil").isNotEmpty());
    }

    @Test
    void adminCreatesUserWithBcryptPassword() throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .param("username", "testadmin")
                        .param("password", "Test-only-password-123!"))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);

        mockMvc.perform(post("/api/v1/admin/users")
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "newuser",
                                  "email": "newuser@example.com",
                                  "displayName": "New User",
                                  "password": "New-user-password-123!",
                                  "role": "USER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("newuser"))
                .andExpect(jsonPath("$.role").value("USER"));

        var created = users.findByUsername("newuser").orElseThrow();
        assertThat(created.getPasswordHash()).startsWith("$2");
        assertThat(created.getPasswordHash()).doesNotContain("New-user-password-123!");
    }

    @Test
    void userRoleCannotAccessAdminApi() throws Exception {
        userAccountService.createUser(
                null,
                "standarduser",
                null,
                "Standard User",
                "Standard-user-password-123!",
                UserRole.USER
        );

        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .param("username", "standarduser")
                        .param("password", "Standard-user-password-123!"))
                .andExpect(status().isOk())
                .andReturn();

        mockMvc.perform(get("/api/v1/admin/users")
                        .session((MockHttpSession) login.getRequest().getSession(false)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void changesInitialPasswordAndLogsOut() throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .param("username", "testadmin")
                        .param("password", "Test-only-password-123!"))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);

        mockMvc.perform(post("/api/v1/auth/change-password")
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currentPassword": "Test-only-password-123!",
                                  "newPassword": "Changed-test-password-456!"
                                }
                                """))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(false));

        mockMvc.perform(post("/api/v1/auth/logout")
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));

        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized());
    }
}
