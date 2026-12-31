package com.trustledger.core.shared.security;

import static com.trustledger.core.KeycloakTokens.SMOKE_CLIENT;
import static com.trustledger.core.KeycloakTokens.WEB_CLIENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.trustledger.core.KeycloakContainer;
import com.trustledger.core.KeycloakTokens;
import com.trustledger.core.KeycloakTokens.TokenResponse;
import com.trustledger.core.shared.demo.DemoSeedIds;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Proves the live demo's realm file {@code infra/demo/keycloak/realm-demo.json} (Day 33, ADR 0024) against a real
 * Keycloak: the "Public demo safety" rules (one shared password and no OTP for the fixed demo users, no
 * self-registration, no account console) and that its tokens fit the API exactly like the project realm's do (seeded
 * subjects, audience, one role each, and the issuer/keys split the demo compose file configures).
 * <p>
 * No Spring context: only Keycloak, plus {@link SecurityConfig#jwtDecoder(String, String, List)}, the decoder both
 * apps build from their properties.
 */
class DemoRealmIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> APP_ROLES = Set.of("CUSTOMER", "COMPLIANCE_OFFICER", "ADMIN", "AUDITOR");
    private static final String DEMO_ORIGIN = "https://" + KeycloakContainer.DEMO_DOMAIN;
    private static final String PKCE_CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

    static KeycloakContainer keycloak;

    @BeforeAll
    static void startKeycloak() {
        keycloak = KeycloakContainer.demoRealm();
        keycloak.start();
    }

    @AfterAll
    static void stopKeycloak() {
        if (keycloak != null) {
            keycloak.stop();
        }
    }

    @ParameterizedTest(name = "{0} signs in with the shared password and no OTP, role {1} only")
    @CsvSource({
            "customer1, CUSTOMER",
            "customer2, CUSTOMER",
            "officer1,  COMPLIANCE_OFFICER",
            "officer2,  COMPLIANCE_OFFICER",
            "admin1,    ADMIN",
            "auditor1,  AUDITOR",
    })
    void everyDemoUserSignsInWithoutOtpAndHasExactlyTheirRole(String username, String role) {
        TokenResponse response = KeycloakTokens.passwordGrant(keycloak, SMOKE_CLIENT, username, null);
        assertThat(response.status()).as("login of %s: %s", username, response.body()).isEqualTo(200);

        JsonNode claims = KeycloakTokens.claims(response.accessToken());
        List<String> appRoles = new ArrayList<>();
        claims.path("realm_access").path("roles").forEach(r -> {
            if (APP_ROLES.contains(r.asString())) {
                appRoles.add(r.asString());
            }
        });
        assertThat(appRoles).containsExactly(role);
        assertThat(claims.path("aud").toString()).contains("trustledger-api");
        assertThat(claims.path("exp").asLong() - claims.path("iat").asLong()).isEqualTo(300);
    }

    @ParameterizedTest(name = "customer{0} has the Keycloak ID the demo seed uses")
    @ValueSource(ints = {1, 2})
    void demoCustomersHaveTheSeededKeycloakIds(int n) {
        TokenResponse response = KeycloakTokens.passwordGrant(keycloak, SMOKE_CLIENT, DemoSeedIds.username(n), null);

        assertThat(KeycloakTokens.claims(response.accessToken()).path("sub").asString())
                .isEqualTo(DemoSeedIds.subject(n));
    }

    @Test
    void wrongPasswordIsRefused() {
        TokenResponse response = KeycloakTokens.post(keycloak.tokenEndpoint(), Map.of(
                "grant_type", "password", "client_id", SMOKE_CLIENT, "username", "customer1",
                "password", "not-the-demo-password"));

        assertThat(response.status()).isIn(400, 401); // Keycloak 26 answers 400 for a public client
        assertThat(response.error()).isEqualTo("invalid_grant");
        assertThat(response.accessToken()).isEmpty();
    }

    @Test
    void realmAllowsNoSelfRegistrationPasswordResetOrLockout() {
        JsonNode realm = admin("/admin/realms/demo");

        assertThat(realm.path("registrationAllowed").asBoolean()).isFalse();
        assertThat(realm.path("resetPasswordAllowed").asBoolean()).isFalse();
        assertThat(realm.path("editUsernameAllowed").asBoolean()).isFalse();
        // The password is public: a lockout would only let any visitor lock every visitor out.
        assertThat(realm.path("bruteForceProtected").asBoolean()).isFalse();
    }

    @ParameterizedTest(name = "{0} has no OTP and no account-console role")
    @ValueSource(strings = {"customer1", "customer2", "officer1", "officer2", "admin1", "auditor1"})
    void usersHaveNoOtpAndCannotUseTheAccountConsole(String username) {
        String userId = admin("/admin/realms/demo/users?exact=true&username=" + username).get(0).path("id").asString();
        String accountClientId = admin("/admin/realms/demo/clients?clientId=account").get(0).path("id").asString();

        List<String> credentialTypes = new ArrayList<>();
        admin("/admin/realms/demo/users/" + userId + "/credentials")
                .forEach(c -> credentialTypes.add(c.path("type").asString()));
        assertThat(credentialTypes).containsExactly("password");

        // Effective (composite) roles of the account client: manage-account would let visitors change the password.
        assertThat(admin("/admin/realms/demo/users/" + userId + "/role-mappings/clients/" + accountClientId
                + "/composite")).isEmpty();
    }

    @Test
    void webClientDoesNotAllowThePasswordGrant() {
        TokenResponse response = KeycloakTokens.passwordGrant(keycloak, WEB_CLIENT, "customer1", null);

        assertThat(response.status()).isIn(400, 401);
        assertThat(response.error()).isEqualTo("unauthorized_client");
    }

    @Test
    void webClientRequiresPkceAndRedirectsOnlyToTheDemoDomain() {
        HttpResponse<String> withoutPkce = KeycloakTokens.get(authorize(DEMO_ORIGIN + "/callback", false));
        assertThat(withoutPkce.statusCode()).isEqualTo(302);
        assertThat(withoutPkce.headers().firstValue("Location")).get().asString()
                .startsWith(DEMO_ORIGIN + "/callback")
                .contains("error=invalid_request")
                .contains("code_challenge");

        assertThat(KeycloakTokens.get(authorize(DEMO_ORIGIN + "/callback", true)).statusCode())
                .isEqualTo(200); // the login page

        for (String elsewhere : List.of("http://localhost:5173/callback", "http://" + KeycloakContainer.DEMO_DOMAIN
                + "/callback", "https://evil.example.test/callback")) {
            assertThat(KeycloakTokens.get(authorize(elsewhere, true)).statusCode()).as(elsewhere).isEqualTo(400);
        }
    }

    @Test
    void apiDecoderAcceptsDemoTokensWithThePublicIssuerAndKeysFromTheJwkSetUri() {
        String token = KeycloakTokens.passwordGrant(keycloak, SMOKE_CLIENT, "customer1", null).accessToken();
        String certs = keycloak.issuerUri() + "/protocol/openid-connect/certs";

        JwtDecoder decoder = SecurityConfig.jwtDecoder(keycloak.issuerUri(), certs, List.of("trustledger-api"));
        Jwt jwt = decoder.decode(token);
        assertThat(jwt.getSubject()).isEqualTo(DemoSeedIds.subject(1));

        // A token of the demo realm is not one of the configured issuer's, however valid its signature.
        JwtDecoder otherIssuer = SecurityConfig.jwtDecoder(keycloak.baseUrl() + "/realms/trustledger", certs,
                List.of("trustledger-api"));
        assertThatExceptionOfType(JwtValidationException.class).isThrownBy(() -> otherIssuer.decode(token));
    }

    private static String authorize(String redirectUri, boolean pkce) {
        String url = keycloak.issuerUri() + "/protocol/openid-connect/auth?client_id=" + WEB_CLIENT
                + "&response_type=code&scope=openid&redirect_uri="
                + URLEncoder.encode(redirectUri, StandardCharsets.UTF_8);
        return pkce ? url + "&code_challenge=" + PKCE_CHALLENGE + "&code_challenge_method=S256" : url;
    }

    private static JsonNode admin(String path) {
        TokenResponse login = KeycloakTokens.adminToken(keycloak);
        assertThat(login.status()).as("admin login: %s", login.body()).isEqualTo(200);
        HttpResponse<String> response = KeycloakTokens.get(keycloak.baseUrl() + path, login.accessToken());
        assertThat(response.statusCode()).as("GET %s: %s", path, response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }
}
