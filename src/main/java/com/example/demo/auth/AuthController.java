package com.example.demo.auth;

import com.example.demo.auth.dto.JoinDto;
import com.example.demo.auth.dto.LoginDto;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RequestMapping
@RequiredArgsConstructor
@RestController
@Slf4j
public class AuthController{

    private final AuthService authService;

    @PostMapping("/auth/login")
    public boolean login(@RequestBody LoginDto loginDto, HttpSession session){
        log.info(loginDto.toString());
        UserDetails user = authService.login(loginDto);
        session.setAttribute("principal", user);
        return true;
    }

    @PostMapping("/auth/join")
    public boolean join(@RequestBody JoinDto joinDto){
        log.debug(joinDto.toString());
        return authService.join(joinDto.getUsername(), joinDto.getPassword(), joinDto.getRoles());
    }

    @GetMapping("/auth/logout")
    public boolean logout(HttpSession session){
        session.invalidate();
        return true;
    }
}
