package com.bitcoinwatch.user.api;

import java.util.List;

import jakarta.validation.Valid;

import com.bitcoinwatch.security.AppUserPrincipal;
import com.bitcoinwatch.user.UserAccountService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    private final UserAccountService userAccountService;

    public AdminUserController(UserAccountService userAccountService) {
        this.userAccountService = userAccountService;
    }

    @GetMapping
    public List<AdminUserResponse> list() {
        return userAccountService.listUsers().stream().map(AdminUserResponse::from).toList();
    }

    @PostMapping
    public ResponseEntity<AdminUserResponse> create(
            @AuthenticationPrincipal AppUserPrincipal principal,
            @Valid @RequestBody CreateUserRequest request
    ) {
        AdminUserResponse response = AdminUserResponse.from(userAccountService.createUser(
                principal.getId(),
                request.username(),
                request.email(),
                request.displayName(),
                request.password(),
                request.role()
        ));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PatchMapping("/{userId}/status")
    public ResponseEntity<Void> changeStatus(
            @AuthenticationPrincipal AppUserPrincipal principal,
            @PathVariable Long userId,
            @Valid @RequestBody ChangeUserStatusRequest request
    ) {
        userAccountService.changeStatus(principal.getId(), userId, request.status());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{userId}/unlock")
    public ResponseEntity<Void> unlock(
            @AuthenticationPrincipal AppUserPrincipal principal,
            @PathVariable Long userId
    ) {
        userAccountService.unlock(principal.getId(), userId);
        return ResponseEntity.noContent().build();
    }
}
