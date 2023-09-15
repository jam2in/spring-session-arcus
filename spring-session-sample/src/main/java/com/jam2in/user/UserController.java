package com.jam2in.user;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/users/me")
public class UserController {
  @GetMapping("/admin")
  public String getMeAdmin(@AuthenticationPrincipal User user) {
	return user.toString();
  }

  @GetMapping("/guest")
  public String getMeGuest(@AuthenticationPrincipal User user) {
	return user.toString();
  }
}
