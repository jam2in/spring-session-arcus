package com.example.demo.auth.entity;

import com.example.demo.CustomAuthorityDeserializer;
import com.example.demo.auth.enums.Role;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.persistence.*;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;


import java.io.Serializable;

@Entity
@Getter
public class UserRole implements Serializable {
    private static final long serialVersionUID= 0L;
    @Id @GeneratedValue
    private Long id;
    @Enumerated(EnumType.STRING)
    @JsonDeserialize(using = CustomAuthorityDeserializer.class)
    private Role role;
    @JoinColumn(name = "user_id")
    @ManyToOne(fetch = FetchType.LAZY)
    @JsonIgnore
    private User user;

    public UserRole(Long id, Role role, User user) {
        this.id = id;
        this.role = role;
        this.user = user;
    }

    public UserRole() {

    }
}
