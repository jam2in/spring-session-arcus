package com.example.demo.auth.dto;

import com.example.demo.auth.enums.Role;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.util.List;

@Data
@AllArgsConstructor
@ToString
@NoArgsConstructor
public class JoinDto {
    private String username;
    private String password;
    private List<Role> roles;
}
