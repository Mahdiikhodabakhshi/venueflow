package com.venueflow.configuration;

import jakarta.servlet.http.Cookie;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(ApplicationConfiguration.class)
public class SecurityConfiguration {
    private static final Logger log =
            LoggerFactory.getLogger(SecurityConfiguration.class);
    private static final Set<String> APPLICATION_ROLES = Arrays.stream(ApplicationRole.values())
            .map(ApplicationRole::name)
            .collect(Collectors.toUnmodifiableSet());

    private static final String UNAUTHORIZED_RESPONSE = """
            {
              "type": "about:blank",
              "title": "Unauthorized",
              "status": 401,
              "detail": "Authentication is required."
            }
            """;

    private static final String FORBIDDEN_RESPONSE = """
            {
              "type": "about:blank",
              "title": "Forbidden",
              "status": 403,
              "detail": "Access is denied."
            }
            """;

    @Bean
    OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService() {
        var delegate = new OidcUserService();

        return request -> {
            OidcUser user = delegate.loadUser(request);

            Set<GrantedAuthority> authorities = new HashSet<>(user.getAuthorities());

            extractApplicationRoles(user).stream()
                    .filter(APPLICATION_ROLES::contains)
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                    .forEach(authorities::add);

            return new DefaultOidcUser(
                    authorities,
                    user.getIdToken(),
                    user.getUserInfo(),
                    "sub"
            );
        };
    }

    @Bean
    @Order(1)
    @Profile("docker")
    SecurityFilterChain monitoringSecurityFilterChain(
            HttpSecurity http,
            @Value("${management.server.port}") int managementPort
    ) throws Exception {

        http
                .securityMatcher(request ->
                                         request.getLocalPort() == managementPort)
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(
                                HttpMethod.GET,
                                "/actuator/health",
                                "/actuator/prometheus"
                        ).permitAll()
                        .anyRequest().denyAll())
                .requestCache(cache ->
                                      cache.requestCache(new NullRequestCache()));

        return http.build();
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            ClientRegistrationRepository registrations,
            OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService,
            ApplicationConfiguration applicationConfiguration,
            @Value("${server.servlet.session.cookie.name:JSESSIONID}") String sessionCookieName,
            @Value("${server.servlet.session.cookie.path:/}") String sessionCookiePath
    ) throws Exception {

        var resolver = new DefaultOAuth2AuthorizationRequestResolver(
                registrations,
                "/oauth2/authorization"
        );

        resolver.setAuthorizationRequestCustomizer(
                OAuth2AuthorizationRequestCustomizers.withPkce());

        var oidcLogoutSuccessHandler = new OidcClientInitiatedLogoutSuccessHandler(registrations);
        String frontendUrl = applicationConfiguration.frontendUrl();
        oidcLogoutSuccessHandler.setPostLogoutRedirectUri(
                frontendUrl.endsWith("/") ? frontendUrl : frontendUrl + "/");

        Cookie sessionCookie = new Cookie(sessionCookieName, "");
        sessionCookie.setPath(sessionCookiePath);
        sessionCookie.setMaxAge(0);
        var clearSessionCookie = new CookieClearingLogoutHandler(sessionCookie);

        var apiMatcher = PathPatternRequestMatcher.withDefaults()
                .matcher("/api/**");


        http
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(
                                "/oauth2/**",
                                "/login/**",
                                "/error"
                        ).permitAll()

                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/events",
                                "/api/events/*/publish"
                        ).hasRole(ApplicationRole.ADMIN.name())

                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/events/*/reservations",
                                "/api/reservations/*/cancel"
                        ).hasRole(ApplicationRole.CUSTOMER.name())

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/reservations",
                                "/api/reservations/*"
                        ).hasRole(ApplicationRole.CUSTOMER.name())

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/events",
                                "/api/events/*"
                        ).permitAll()

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/auth/me"
                        ).authenticated()
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/auth/csrf"
                        ).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/logout").authenticated()
                        .anyRequest().denyAll())
                .oauth2Login(login -> login
                        .authorizationEndpoint(endpoint -> endpoint
                                .authorizationRequestResolver(resolver))
                        .userInfoEndpoint(userInfo -> userInfo
                                .oidcUserService(oidcUserService))
                        .defaultSuccessUrl(
                                frontendUrl.endsWith("/") ? frontendUrl : frontendUrl + "/",
                                true
                        ))
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .addLogoutHandler(clearSessionCookie)
                        .logoutSuccessHandler(oidcLogoutSuccessHandler))
                .requestCache(cache -> cache
                        .requestCache(new NullRequestCache()))
                .exceptionHandling(exceptions -> exceptions
                        .defaultAuthenticationEntryPointFor(
                                (request, response, exception) -> {
                                    response.setStatus(401);
                                    response.setContentType(
                                            "application/problem+json");
                                    response.setCharacterEncoding("UTF-8");
                                    response.getWriter()
                                            .write(UNAUTHORIZED_RESPONSE);
                                },
                                apiMatcher
                        )
                        .accessDeniedHandler(
                                (request, response, exception) -> {

                                    response.setStatus(403);
                                    response.setContentType(
                                            "application/problem+json");
                                    response.setCharacterEncoding("UTF-8");
                                    response.getWriter()
                                            .write(FORBIDDEN_RESPONSE);
                                }));

        // CSRF remains enabled.
        return http.build();
    }

    private static Set<String> extractApplicationRoles(OidcUser user) {
        Set<String> roles = new HashSet<>();
        addClaimRoles(roles, user.getIdToken().getClaimAsStringList("application_roles"));
        addRealmAccessRoles(roles, user.getIdToken().getClaim("realm_access"));
        if (user.getUserInfo() != null) {
            addClaimRoles(roles, user.getUserInfo().getClaimAsStringList("application_roles"));
            addRealmAccessRoles(roles, user.getUserInfo().getClaim("realm_access"));
        }
        return roles;
    }

    private static void addClaimRoles(Set<String> target, List<String> claimRoles) {
        if (claimRoles != null) {
            target.addAll(claimRoles);
        }
    }

    private static void addRealmAccessRoles(Set<String> target, Object realmAccessClaim) {
        if (realmAccessClaim instanceof Map<?, ?> realmAccess) {
            Object rawRoles = realmAccess.get("roles");
            if (rawRoles instanceof Collection<?> collection) {
                for (Object item : collection) {
                    if (item instanceof String role) {
                        target.add(role);
                    }
                }
            }
        }
    }
}
