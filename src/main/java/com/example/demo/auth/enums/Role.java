package com.example.demo.auth.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.security.core.GrantedAuthority;

import java.io.Serializable;

@Getter
@AllArgsConstructor
public enum Role implements GrantedAuthority, Serializable {
    ROLE_USER, ROLE_ADMIN, ROLE_GUEST;

    private static final long serialVersionUID= 1;
    @Override
    public String getAuthority() {
        return this.name();
    }

    @JsonCreator
    public static Role from(String value) {
        for (Role status : Role.values()) {
            if (status.getValue().equals(value)) {
                return status;
            }
        }
        return null;
    }

    @JsonValue
    public String getValue() {
        return name();
    }
}
