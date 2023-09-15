package com.jam2in.auth;

import com.jam2in.auth.dto.JoinDto;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RequestMapping
@RequiredArgsConstructor
@RestController
@Slf4j
public class AuthController {

  private final AuthService authService;

  @PostMapping("/auth/join")
  public String join(@RequestBody JoinDto joinDto) {
	log.debug(joinDto.toString());
	return authService.join(joinDto.getUsername(), joinDto.getPassword(), joinDto.getRoles())
	  .toString();
  }

  @GetMapping("/auth/logout")
  public boolean logout(HttpSession session) {
	session.invalidate();
	return true;
  }
}
