package com.example.demo.auth.entity;

import com.example.demo.CustomAuthorityDeserializer;
import com.example.demo.auth.enums.Role;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.io.Serializable;
import lombok.Getter;

@Entity
@Getter
public class UserRole implements Serializable {

    private static final long serialVersionUID = 0L;
    @Id
    @GeneratedValue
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
