package com.jam2in.security;

import com.jam2in.user.User;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class ArcusSessionAuthorizeFilter extends OncePerRequestFilter {

	public Authentication attemptAuthentication(HttpServletRequest request)
			throws AuthenticationException {
		HttpSession session = request.getSession(false);
		if (session == null) {
			return null;
		}
		User principal = (User) session.getAttribute("principal");
		if (principal == null) {
			return null;
		}
		return new SessionAuthenticationToken(principal, principal.getAuthorities());
	}


	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
									FilterChain filterChain) throws ServletException, IOException {
		Authentication authentication = attemptAuthentication(request);
		SecurityContextHolder.getContext().setAuthentication(authentication);
		filterChain.doFilter(request, response);
	}
}
