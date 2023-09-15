package com.jam2in.auth;

import com.jam2in.user.Role;
import com.jam2in.user.User;
import com.jam2in.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AuthService {
  private final UserService userService;
  private final PasswordEncoder passwordEncoder;

  public User join(String username, String password, List<Role> roles) {
	return userService.createUser(username, passwordEncoder.encode(password), roles);
  }
}
