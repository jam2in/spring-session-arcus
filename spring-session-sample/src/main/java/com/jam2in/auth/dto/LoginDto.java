package com.jam2in.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import lombok.ToString;

@AllArgsConstructor
@ToString
@Getter
@NoArgsConstructor(force = true)
public class LoginDto {
  @NonNull
  private String username;
  @NonNull
  private String password;
}
