package com.example.demo.auth.User;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/user")
public class UserController {
    @GetMapping("/me")
    public UserDetails getMe(Authentication authentication){
        return (UserDetails) authentication.getDetails();
    }

    @GetMapping("/guest")
    public UserDetails getMeGuest(Authentication authentication){
        return (UserDetails) authentication.getDetails();
    }
}
