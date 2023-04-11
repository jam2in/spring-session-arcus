package com.example.demo.auth.dto;

import lombok.*;
import lombok.extern.slf4j.Slf4j;

@Data
@AllArgsConstructor
@Slf4j
@ToString
@NoArgsConstructor
public class LoginDto {
    @NonNull
    private String username;
    @NonNull
    private String password;
}
