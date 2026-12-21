package com.bitcoinwatch.security;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

import com.bitcoinwatch.user.UserAccountService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.session.HttpSessionEventPublisher;

@Configuration
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder(SecurityProperties properties) {
        return new BCryptPasswordEncoder(properties.bcryptStrength());
    }

    @Bean
    HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            UserAccountService userAccountService
    ) throws Exception {
        CsrfTokenRequestAttributeHandler csrfRequestHandler = new CsrfTokenRequestAttributeHandler();
        csrfRequestHandler.setCsrfRequestAttributeName(null);

        http
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(
                                "/api/v1/auth/csrf",
                                "/api/v1/auth/login",
                                "/api/v1/system/status",
                                "/actuator/health",
                                "/actuator/info",
                                "/error"
                        ).permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .csrf(csrf -> csrf.csrfTokenRequestHandler(csrfRequestHandler))
                .formLogin(form -> form
                        .loginPage("/api/v1/auth/login")
                        .loginProcessingUrl("/api/v1/auth/login")
                        .successHandler((request, response, authentication) -> {
                            userAccountService.recordLoginSuccess(authentication.getName());
                            writeJson(response, HttpStatus.OK, "{\"authenticated\":true}");
                        })
                        .failureHandler((request, response, exception) -> {
                            var failure = exception instanceof BadCredentialsException
                                    ? userAccountService.recordLoginFailure(request.getParameter("username"))
                                    : userAccountService.currentLoginFailureStatus(request.getParameter("username"));
                            if (failure.locked()) {
                                writeLockedJson(response, failure.lockedUntil());
                                return;
                            }
                            writeJson(
                                    response,
                                    HttpStatus.UNAUTHORIZED,
                                    "{\"code\":\"AUTHENTICATION_FAILED\",\"message\":\"아이디 또는 비밀번호를 확인해 주세요.\"}"
                            );
                        })
                        .permitAll()
                )
                .logout(logout -> logout
                        .logoutUrl("/api/v1/auth/logout")
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler((request, response, authentication) ->
                                writeJson(response, HttpStatus.OK, "{\"authenticated\":false}"))
                )
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionFixation(fixation -> fixation.changeSessionId())
                        .maximumSessions(4)
                        .maxSessionsPreventsLogin(false)
                )
                .requestCache(cache -> cache.disable())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) -> writeJson(
                                response,
                                HttpStatus.UNAUTHORIZED,
                                "{\"code\":\"UNAUTHENTICATED\",\"message\":\"로그인이 필요합니다.\"}"
                        ))
                        .accessDeniedHandler((request, response, exception) -> writeJson(
                                response,
                                HttpStatus.FORBIDDEN,
                                "{\"code\":\"ACCESS_DENIED\",\"message\":\"요청 권한이 없습니다.\"}"
                        ))
                );

        return http.build();
    }

    private static void writeJson(
            jakarta.servlet.http.HttpServletResponse response,
            HttpStatus status,
            String body
    ) throws IOException {
        response.setStatus(status.value());
        response.setCharacterEncoding("UTF-8");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(body);
    }

    private static void writeLockedJson(
            jakarta.servlet.http.HttpServletResponse response,
            Instant lockedUntil
    ) throws IOException {
        if (lockedUntil != null) {
            long seconds = Math.max(1, Duration.between(Instant.now(), lockedUntil).toSeconds());
            response.setHeader("Retry-After", Long.toString(seconds));
        }
        String until = lockedUntil == null ? "null" : "\"" + lockedUntil + "\"";
        writeJson(
                response,
                HttpStatus.LOCKED,
                "{\"code\":\"ACCOUNT_LOCKED\",\"message\":\"계정이 잠겼습니다. 잠금 해제 시각 이후 다시 시도해 주세요.\",\"lockedUntil\":" + until + "}"
        );
    }
}
