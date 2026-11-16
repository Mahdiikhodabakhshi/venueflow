package com.venueflow.reservation.application.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Request payload for creating a reservation. Customer PII is redacted in {@link #toString()} so it
 * never appears in application logs.
 */
public record CreateReservationDto(
        @NotBlank @Size(max = 150) String customerName,
        @NotBlank @Email @Size(max = 254) String customerEmail,
        @NotNull @Positive Integer quantity) {

    @Override
    public String toString() {
        return "CreateReservationDto[customerName=[REDACTED], customerEmail=[REDACTED], quantity=" + quantity + "]";
    }
}
