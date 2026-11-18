package com.venueflow.user.application.dto;

public record CsrfResponse(
        String headerName,
        String parameterName,
        String token
) {
}
