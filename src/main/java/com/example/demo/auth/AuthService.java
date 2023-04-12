package com.example.demo.auth;

import com.example.demo.auth.User.UserService;
import com.example.demo.auth.UserRole.UserRoleService;
import com.example.demo.auth.entity.User;
import com.example.demo.auth.enums.Role;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final SessionRepository sessionRepository;
    private final UserRoleService userRoleService;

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
