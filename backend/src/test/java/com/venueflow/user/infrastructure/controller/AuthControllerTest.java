package com.venueflow.user.infrastructure.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.venueflow.configuration.SecurityConfiguration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest({AuthController.class, CsrfController.class})
@Import(SecurityConfiguration.class)
class AuthControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ClientRegistrationRepository clientRegistrationRepository;

    @Test
    void meReturnsUnauthorizedJsonForAnonymousUser() throws Exception {
        mvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("application/problem+json")))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void meReturnsMinimalUserInfoWithNoStoreCacheControl() throws Exception {
        mvc.perform(get("/api/auth/me")
                        .with(oidcLogin()
                                .idToken(token -> token
                                        .issuer("http://localhost:8180/realms/venueflow")
                                        .subject("cust-sub-1")
                                        .claim("preferred_username", "alice.rivera")
                                        .claim("name", "Alice Rivera")
                                        .claim("email", "alice@example.com")
                                        .claim("application_roles", List.of("CUSTOMER")))
                                .authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.issuer").value("http://localhost:8180/realms/venueflow"))
                .andExpect(jsonPath("$.subject").value("cust-sub-1"))
                .andExpect(jsonPath("$.username").value("alice.rivera"))
                .andExpect(jsonPath("$.name").value("Alice Rivera"))
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"))
                .andExpect(jsonPath("$.idToken").doesNotExist())
                .andExpect(jsonPath("$.accessToken").doesNotExist());
    }

    @Test
    void csrfReturnsTokenWithNoStoreCacheControl() throws Exception {
        mvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.headerName").isNotEmpty())
                .andExpect(jsonPath("$.parameterName").isNotEmpty())
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void logoutRequiresCsrfAndRedirectsToKeycloakEndSessionEndpoint() throws Exception {
        ClientRegistration registration = ClientRegistration.withRegistrationId("keycloak")
                .clientId("venueflow-bff")
                .clientSecret("test-secret")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("openid", "profile", "email")
                .authorizationUri("http://localhost:8180/realms/venueflow/protocol/openid-connect/auth")
                .tokenUri("http://localhost:8180/realms/venueflow/protocol/openid-connect/token")
                .jwkSetUri("http://localhost:8180/realms/venueflow/protocol/openid-connect/certs")
                .userInfoUri("http://localhost:8180/realms/venueflow/protocol/openid-connect/userinfo")
                .userNameAttributeName(IdTokenClaimNames.SUB)
                .providerConfigurationMetadata(Map.of(
                        "end_session_endpoint",
                        "http://localhost:8180/realms/venueflow/protocol/openid-connect/logout"))
                .build();
        when(clientRegistrationRepository.findByRegistrationId("keycloak")).thenReturn(registration);

        mvc.perform(post("/api/auth/logout")
                        .with(oidcLogin()
                                .clientRegistration(registration)
                                .idToken(token -> token
                                        .issuer("http://localhost:8180/realms/venueflow")
                                        .subject("cust-sub-1"))))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/auth/logout")
                        .with(oidcLogin()
                                .clientRegistration(registration)
                                .idToken(token -> token
                                        .issuer("http://localhost:8180/realms/venueflow")
                                        .subject("cust-sub-1")))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        containsString("http://localhost:8180/realms/venueflow/protocol/openid-connect/logout")))
                .andExpect(header().string(HttpHeaders.LOCATION,
                        containsString("post_logout_redirect_uri=http://localhost:4200/")));
    }
}
