package com.example.demo.auth.UserRole;

import com.example.demo.auth.entity.User;
import com.example.demo.auth.entity.UserRole;
import com.example.demo.auth.enums.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class UserRoleService {
    private final UserRoleRepository userRoleRepository;

    public boolean assignUserRoles(List<Role> roles, User user){
        List<UserRole> userRoles = roles.stream().map(role -> new UserRole(null, role, user)).collect(Collectors.toList());
        userRoleRepository.saveAll(userRoles);
        return true;
    }
}
