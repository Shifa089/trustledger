package com.trustledger.core;

import java.nio.file.Path;
import java.time.Duration;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Real Keycloak (same image as infra/docker-compose.yml) importing a real realm file of the repository, so tests
 * prove the realm file itself works: {@code infra/keycloak/realm-trustledger.json} by default, or the live demo's
 * {@code infra/demo/keycloak/realm-demo.json} ({@link #demoRealm()}). The placeholders in the realm files are filled
 * from these fixed, obviously fake, test-only values.
 */
public class KeycloakContainer extends GenericContainer<KeycloakContainer> {

    public static final String IMAGE = "quay.io/keycloak/keycloak:26.8.2";
    public static final String REALM = "trustledger";
    public static final String DEMO_REALM = "demo";
    /** Stands in for the live demo's domain in realm-demo.json (redirect URIs of trustledger-web). */
    public static final String DEMO_DOMAIN = "demo.example.test";
    public static final String TEST_USER_PASSWORD = "test-only-Passw0rd!";
    /** Raw TOTP secret as Keycloak stores it (HMAC key = its UTF-8 bytes). Test-only. */
    public static final String TEST_TOTP_SECRET = "test-only-totp-secret-0123";
    public static final String ADMIN_USERNAME = "admin";
    public static final String ADMIN_PASSWORD = "test-only-admin";

    private static final int HTTP_PORT = 8080;
    private static final int MANAGEMENT_PORT = 9000;
    /** Maven runs core-app tests with the module directory as working directory. */
    private static final Path REALM_FILE = Path.of("..", "infra", "keycloak", "realm-trustledger.json");
    private static final Path DEMO_REALM_FILE = Path.of("..", "infra", "demo", "keycloak", "realm-demo.json");

    private final String realm;

    /** The project's realm {@code trustledger} (local development and every other test). */
    public KeycloakContainer() {
        this(REALM, REALM_FILE);
        withEnv("TRUSTLEDGER_DEV_USER_PASSWORD", TEST_USER_PASSWORD);
        withEnv("TRUSTLEDGER_DEV_TOTP_SECRET", TEST_TOTP_SECRET);
    }

    private KeycloakContainer(String realm, Path realmFile) {
        super(DockerImageName.parse(IMAGE));
        this.realm = realm;
        withCommand("start-dev", "--import-realm");
        withEnv("KC_HEALTH_ENABLED", "true");
        withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", ADMIN_USERNAME);
        withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", ADMIN_PASSWORD);
        withCopyFileToContainer(MountableFile.forHostPath(realmFile),
                "/opt/keycloak/data/import/" + realmFile.getFileName());
        withExposedPorts(HTTP_PORT, MANAGEMENT_PORT);
        waitingFor(Wait.forHttp("/health/ready").forPort(MANAGEMENT_PORT)
                .withStartupTimeout(Duration.ofMinutes(3)));
    }

    /** The live demo's realm {@code demo} (Day 33, infra/demo): same users, one password, no OTP. */
    public static KeycloakContainer demoRealm() {
        return new KeycloakContainer(DEMO_REALM, DEMO_REALM_FILE)
                .withEnv("TRUSTLEDGER_DEMO_USER_PASSWORD", TEST_USER_PASSWORD)
                .withEnv("TRUSTLEDGER_DEMO_DOMAIN", DEMO_DOMAIN);
    }

    public String baseUrl() {
        return "http://" + getHost() + ":" + getMappedPort(HTTP_PORT);
    }

    public String realm() {
        return realm;
    }

    public String issuerUri() {
        return baseUrl() + "/realms/" + realm;
    }

    public String tokenEndpoint() {
        return issuerUri() + "/protocol/openid-connect/token";
    }
}
