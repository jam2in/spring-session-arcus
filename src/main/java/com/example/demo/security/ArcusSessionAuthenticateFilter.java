package com.example.demo.security;

import com.example.demo.auth.dto.LoginDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.stereotype.Component;

@Component
public class ArcusSessionAuthenticateFilter extends UsernamePasswordAuthenticationFilter {
  private final UserDetailsService userDetailsService;
  private final ObjectMapper objectMapper;
  private final PasswordEncoder passwordEncoder;

  @Autowired
  public ArcusSessionAuthenticateFilter(AuthenticationManager authenticationManager,
      UserDetailsService userDetailsService,
      ObjectMapper objectMapper, PasswordEncoder passwordEncoder) {
    super(authenticationManager);
    this.userDetailsService = userDetailsService;
    this.objectMapper = objectMapper;
    this.passwordEncoder = passwordEncoder;
  }

  @Override
  public Authentication attemptAuthentication(HttpServletRequest request,
      HttpServletResponse response)
      throws AuthenticationException {
    Authentication authentication = null;
    try {
      LoginDto loginDto = objectMapper.readValue(request.getInputStream(), LoginDto.class);
      UserDetails userDetails = login(loginDto, userDetailsService.loadUserByUsername(loginDto.getUsername()));
      authentication = new SessionAuthenticationToken(userDetails, userDetails.getAuthorities());
    } catch (IOException e) {
      throw new InternalAuthenticationServiceException(e.getMessage(), e);
    }
    return this.getAuthenticationManager().authenticate(authentication);
  }

  public UserDetails login(LoginDto loginDto, UserDetails userDetails){
    if (isIncorrectPassword(loginDto.getPassword(), userDetails.getPassword())) {
      throw new IllegalArgumentException("wrong password");
    }
    return userDetails;
  }
  private boolean isIncorrectPassword(String inputPassword, String encodedPassword){
    return !passwordEncoder.matches(inputPassword, encodedPassword);
  }
  @Override
  protected void successfulAuthentication(HttpServletRequest request,
      HttpServletResponse response,
      FilterChain chain,
      Authentication authResult) {
    request.getSession().setAttribute("principal",authResult.getDetails());
    try {
      response.getWriter().write(
          "login success");
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    } catch (Exception e) {
      logger.error(e.getMessage(), e);
    }
  }

  @Override
  protected void unsuccessfulAuthentication(HttpServletRequest request,
      HttpServletResponse response,
      AuthenticationException failed) throws IOException {
    response.setStatus(HttpStatus.UNAUTHORIZED.value());
    response.setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
    response.getWriter().write("login failed");
    response.getWriter().flush();
    response.getWriter().close();
  }
}
