package com.venueflow.configuration;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

import java.net.URL;

@Component
public class CurrentUser {

    public boolean hasRole(ApplicationRole role) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null
                && authentication.isAuthenticated()
                && authentication.getAuthorities() != null
                && authentication.getAuthorities().stream()
                        .anyMatch(grantedAuthority -> grantedAuthority.getAuthority().equals("ROLE_" + role.name()));
    }

    public Identity requireIdentity() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof OidcUser user)) {
            throw new AuthenticationCredentialsNotFoundException(
                    "Authentication is required."
            );
        }
        return extractIdentity(user);
    }

    public static Identity extractIdentity(OidcUser user) {
        if (user == null) {
            throw new AuthenticationCredentialsNotFoundException(
                    "Authentication with valid OIDC issuer and subject is required."
            );
        }
        URL issuerUrl = user.getIssuer();
        String issuer = issuerUrl != null ? issuerUrl.toString() : user.getClaimAsString("iss");
        String subject = user.getSubject();
        if (issuer == null || issuer.isBlank() || subject == null || subject.isBlank()) {
            throw new AuthenticationCredentialsNotFoundException(
                    "Authentication with valid OIDC issuer and subject is required."
            );
        }
        return new Identity(issuer, subject);
    }
}
