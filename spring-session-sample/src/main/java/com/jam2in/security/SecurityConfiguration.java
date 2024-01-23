package com.jam2in.security;

import com.jam2in.session.data.arcus.config.annotation.web.http.EnableArcusHttpSession;
import com.jam2in.user.Role;
import com.jam2in.user.UserService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;

@Configuration
@EnableWebSecurity
@EnableArcusHttpSession
@RequiredArgsConstructor
public class SecurityConfiguration {
	private final UserService userDetailsService;
	private final ArcusSessionAuthorizeFilter sessionFilter;
	private final ArcusSessionAuthenticateFilter authenticateFilter;

	@Bean
	public SecurityFilterChain springSecurity(HttpSecurity http) throws Exception {
		http.csrf(AbstractHttpConfigurer::disable);
		http.authorizeHttpRequests(
				authorizationManagerRequestMatcherRegistry -> authorizationManagerRequestMatcherRegistry
						.requestMatchers(HttpMethod.GET, "/users/me/admin").hasAuthority(Role.ADMIN.name())
						.requestMatchers(HttpMethod.GET, "/users/me/guest").hasAuthority(Role.GUEST.name())
						.anyRequest()
						.permitAll());
		http.headers(configurer ->
				configurer.frameOptions(HeadersConfigurer.FrameOptionsConfig::disable));
		http.userDetailsService(userDetailsService);
		authenticateFilter.setRequiresAuthenticationRequestMatcher(
				new AntPathRequestMatcher("/auth/login", "POST")
		);
		http.addFilterBefore(authenticateFilter, UsernamePasswordAuthenticationFilter.class);
		http.addFilterBefore(sessionFilter, UsernamePasswordAuthenticationFilter.class);
		http.sessionManagement(configurer -> configurer.sessionFixation().changeSessionId());
		http.logout(httpSecurityLogoutConfigurer -> httpSecurityLogoutConfigurer
				.logoutRequestMatcher(new AntPathRequestMatcher("/auth/logout", "POST"))
				.logoutSuccessHandler((request, response, authentication) -> response.setStatus(HttpServletResponse.SC_OK)));
		return http.build();
	}
}
