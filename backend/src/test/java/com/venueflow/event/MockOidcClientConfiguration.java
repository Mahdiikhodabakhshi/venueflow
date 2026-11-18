package com.venueflow.event;

import java.util.Map;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;

/**
 * Provides an in-memory Keycloak OIDC {@link ClientRegistrationRepository} for integration tests so
 * security configuration boots without reaching a live Keycloak discovery endpoint.
 */
@TestConfiguration
public class MockOidcClientConfiguration {

    @Bean
    ClientRegistrationRepository clientRegistrationRepository() {
        ClientRegistration registration = ClientRegistration.withRegistrationId("keycloak")
                .clientId("venueflow-bff")
                .clientSecret("test-only-secret")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("openid", "profile", "email")
                .authorizationUri(OracleIntegrationTest.TEST_ISSUER + "/protocol/openid-connect/auth")
                .tokenUri(OracleIntegrationTest.TEST_ISSUER + "/protocol/openid-connect/token")
                .jwkSetUri(OracleIntegrationTest.TEST_ISSUER + "/protocol/openid-connect/certs")
                .userInfoUri(OracleIntegrationTest.TEST_ISSUER + "/protocol/openid-connect/userinfo")
                .userNameAttributeName(IdTokenClaimNames.SUB)
                .providerConfigurationMetadata(Map.of(
                        "end_session_endpoint",
                        OracleIntegrationTest.TEST_ISSUER + "/protocol/openid-connect/logout"))
                .build();
        return new InMemoryClientRegistrationRepository(registration);
    }
}
