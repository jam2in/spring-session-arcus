package com.example.demo.auth;

import com.example.demo.auth.User.UserService;
import com.example.demo.auth.UserRole.UserRoleService;
import com.example.demo.auth.dto.LoginDto;
import com.example.demo.auth.entity.User;
import com.example.demo.auth.entity.UserRole;
import com.example.demo.auth.enums.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final SessionRepository sessionRepository;
    private final UserRoleService userRoleService;
    private boolean isIncorrectPassword(String inputPassword, String encodedPassword){
        return !passwordEncoder.matches(inputPassword, encodedPassword);
    }
    public UserDetails login(LoginDto loginDto){
        UserDetails userDetails = userService.loadUserByUsername(loginDto.getUsername());
        if (isIncorrectPassword(loginDto.getPassword(), userDetails.getPassword())) {
            throw new IllegalArgumentException("wrong password");
        }
        return userDetails;
    }

    public boolean join(String username, String password, List<Role> roles) {
        User user = userService.createUser(username, passwordEncoder.encode(password));
        return userRoleService.assignUserRoles(roles, user);
    }

    public boolean logout(String sessionId){
        Session session = sessionRepository.findById(sessionId);
        sessionRepository.deleteById(sessionId);
        return true;
    }

}
