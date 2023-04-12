package com.example.demo.security;

import com.example.demo.auth.User.UserService;
import com.example.demo.auth.enums.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfiguration {
    private final UserService userDetailsService;
    private final ArcusSessionFilter sessionFilter;
    private final ArcusSessionAuthenticateFilter authenticateFilter;

    @Bean
    public SecurityFilterChain springSecurity(HttpSecurity http) throws Exception {
        http.csrf().disable();
        http.authorizeHttpRequests()
                .requestMatchers("/user/me")
                .hasRole(Role.ROLE_ADMIN.name())
            .requestMatchers("/users/guest")
            .hasRole(Role.ROLE_GUEST.name())
                .anyRequest()
                .permitAll();
        http.headers().frameOptions().disable();
        http.userDetailsService(userDetailsService);
        authenticateFilter.setRequiresAuthenticationRequestMatcher(
            new AntPathRequestMatcher("/auth/login", "POST")
        );
        http.addFilterBefore(authenticateFilter, UsernamePasswordAuthenticationFilter.class);
        http.addFilterBefore(sessionFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
