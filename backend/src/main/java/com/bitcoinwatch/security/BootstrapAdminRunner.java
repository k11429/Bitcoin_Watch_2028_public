package com.bitcoinwatch.security;

import com.bitcoinwatch.user.UserAccountService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class BootstrapAdminRunner implements ApplicationRunner {

    private final UserAccountService userAccountService;

    public BootstrapAdminRunner(UserAccountService userAccountService) {
        this.userAccountService = userAccountService;
    }

    @Override
    public void run(ApplicationArguments args) {
        userAccountService.bootstrapAdmin();
    }
}
