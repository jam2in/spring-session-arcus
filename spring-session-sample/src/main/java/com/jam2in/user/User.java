package com.jam2in.user;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

@Entity
@Getter
@NoArgsConstructor
@Table(name = "users")
@ToString
public class User implements UserDetails, Serializable {

  private static final long serialVersionUID = -1;

  @Id
  @GeneratedValue
  private Long id;
  private String password;
  private String username;
  private List<Role> roles = new ArrayList<>();

  @JsonFormat(pattern = "yyyy-MM-dd kk:mm:ss")
  private LocalDateTime createdAt;

  @JsonFormat(pattern = "yyyy-MM-dd kk:mm:ss")
  private LocalDateTime lastAccessedAt;

  @Builder
  public User(Long id, String password, String username, List<Role> roles,
			  LocalDateTime createdAt, LocalDateTime lastAccessedAt) {
	this.id = id;
	this.password = password;
	this.username = username;
	this.roles = roles;
	this.createdAt = createdAt;
	this.lastAccessedAt = lastAccessedAt;
  }

  public static User of(String username, String encodedPassword, List<Role> roles) {
	return User.builder()
	  .username(username)
	  .password(encodedPassword)
	  .roles(roles)
	  .createdAt(LocalDateTime.now())
	  .lastAccessedAt(LocalDateTime.now())
	  .build();
  }

  @Override
  @JsonIgnore
  public Collection<? extends GrantedAuthority> getAuthorities() {
	return this.roles.stream().map(role -> new SimpleGrantedAuthority(role.name())).toList();
  }

  @Override
  @JsonIgnore
  public boolean isAccountNonExpired() {
	return true;
  }

  @Override
  @JsonIgnore
  public boolean isAccountNonLocked() {
	return true;
  }

  @Override
  @JsonIgnore
  public boolean isCredentialsNonExpired() {
	return true;
  }

  @Override
  @JsonIgnore
  public boolean isEnabled() {
	return true;
  }
}
