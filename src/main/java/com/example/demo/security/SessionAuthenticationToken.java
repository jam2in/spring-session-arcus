package com.example.demo.security;

import java.util.Collection;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public class SessionAuthenticationToken extends AbstractAuthenticationToken implements
    Authentication {

  public SessionAuthenticationToken(UserDetails details,
      Collection<? extends GrantedAuthority> authorities) {
    super(authorities);
      if (details == null) {
          return;
      }
    setAuthenticated(true);
    setDetails(details);
  }

  @Override
  public Object getCredentials() {
    return null;
  }

  @Override
  public Object getPrincipal() {
    return getDetails();
  }
}
