package com.venueflow.user.application.dto;
import java.util.List;
public record CurrentUserResponse(
            String issuer,
            String subject,
            String username,
            String name,
            String email,
            List<String> roles
    ) {
    }
