package com.example.demo.auth.entity;

import com.example.demo.auth.enums.Role;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

@Entity
@Getter
@AllArgsConstructor
@Builder
@NoArgsConstructor
@Table(name = "users")
public class User implements UserDetails, Serializable {
    private static final long serialVersionUID = -1;
    @Id
    @GeneratedValue
    private Long id;
    private String password;
    private String username;
    @OneToMany(mappedBy = "user")

    private List<UserRole> roles = new ArrayList<>();
    @JsonFormat(pattern = "yyyy-MM-dd kk:mm:ss")
    private LocalDateTime createdAt;
    @JsonFormat(pattern = "yyyy-MM-dd kk:mm:ss")
    private LocalDateTime lastAccessedAt;
    private boolean locked = false;

    @Transient
    private Duration maxInactiveInterval = Duration.ofSeconds(3600);

    @Transient
    private Instant lastAccessedTime = Instant.now();

    static public User of(String username, String encodedPassword) {
        return User.builder()
            .username(username)
            .password(encodedPassword)
            .createdAt(LocalDateTime.now())
            .lastAccessedAt(LocalDateTime.now())
            .locked(false)
            .build();
    }

    @Override
    @JsonIgnore
    public Collection<? extends GrantedAuthority> getAuthorities() {
        ArrayList<Role> roles = new ArrayList<>();
        this.roles.forEach(role -> roles.add(role.getRole()));
        return roles;
    }

    @Override
    @JsonIgnore
    public boolean isAccountNonExpired() {
        Duration maxAccessInterval = Duration.ofSeconds(7776000); //90일
        return Instant.now().getNano() <= lastAccessedAt.getNano() + maxAccessInterval.getNano();
    }

    @Override
    @JsonIgnore
    public boolean isAccountNonLocked() {
        return locked;
    }

    @Override
    @JsonIgnore
    public boolean isCredentialsNonExpired() {
        return Instant.now().getNano()
            <= lastAccessedTime.getNano() + maxInactiveInterval.getNano();
    }

    @Override
    @JsonIgnore
    public boolean isEnabled() {
        return isAccountNonExpired() && isAccountNonLocked() && isCredentialsNonExpired();
    }
}
