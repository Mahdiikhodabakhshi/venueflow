package com.venueflow.shared.error;

public class ReservationNotFoundException extends RuntimeException {

    private final String reference;

    public ReservationNotFoundException(String reference) {
        super("Reservation '" + reference + "' was not found.");
        this.reference = reference;
    }

    public String getReference() {
        return reference;
    }
}
