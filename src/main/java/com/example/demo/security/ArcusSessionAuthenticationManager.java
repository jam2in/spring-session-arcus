package com.example.demo.security;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetails;

public class ArcusSessionAuthenticationManager implements AuthenticationManager {

  @Override
  public Authentication authenticate(Authentication authentication) throws AuthenticationException {
    if (authentication == null) {
      return null;
    }
    UserDetails details = (UserDetails) authentication.getDetails();
    if (!details.isAccountNonExpired() || !details.isAccountNonLocked()) {
      throw new AuthenticationException("incorrect access") {
        @Override
        public String getMessage() {
          return super.getMessage();
        }
      };
    }
    return authentication;
  }
}
