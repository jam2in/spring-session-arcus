package com.jam2in.auth.dto;

import com.jam2in.user.Role;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import lombok.ToString;

import java.util.List;

@AllArgsConstructor
@ToString
@NoArgsConstructor(force = true)
@Getter
public class JoinDto {
  private String username;
  private String password;
  @NonNull
  private List<Role> roles;
}
