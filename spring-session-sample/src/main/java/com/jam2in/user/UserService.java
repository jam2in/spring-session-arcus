package com.jam2in.user;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class UserService implements UserDetailsService {

  private final UserRepository userRepository;

  @Override
  public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
	return userRepository.findByUsername(username)
	  .orElseThrow(() -> new IllegalArgumentException("user not found"));
  }

  public User createUser(String username, String password, List<Role> roles) {
	User user = User.of(username, password, roles);
	return userRepository.save(user);
  }
}
