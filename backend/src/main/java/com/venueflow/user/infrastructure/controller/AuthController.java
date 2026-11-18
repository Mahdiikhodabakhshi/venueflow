package com.venueflow.user.infrastructure.controller;

import com.venueflow.configuration.ApplicationRole;
import com.venueflow.configuration.CurrentUser;
import com.venueflow.configuration.Identity;
import com.venueflow.user.application.dto.CurrentUserResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Set<String> APPLICATION_ROLES = Arrays.stream(ApplicationRole.values())
            .map(ApplicationRole::name)
            .collect(Collectors.toUnmodifiableSet());

    @GetMapping("/me")
    public ResponseEntity<CurrentUserResponse> currentUser(
            @AuthenticationPrincipal OidcUser user
    ) {
        Identity identity = CurrentUser.extractIdentity(user);

        List<String> roles = user.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith("ROLE_"))
                .map(authority -> authority.substring("ROLE_".length()))
                .filter(APPLICATION_ROLES::contains)
                .distinct()
                .sorted()
                .toList();

        var response = new CurrentUserResponse(
                identity.issuer(),
                identity.subject(),
                user.getPreferredUsername(),
                user.getFullName(),
                user.getEmail(),
                roles
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }
}
