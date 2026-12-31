package com.trustledger.core.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.trustledger.core.TestcontainersConfiguration;
import com.trustledger.core.audit.domain.AuditAction;
import com.trustledger.core.shared.audit.Audited;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * FR-A-1 "every state-changing action writes an audit event", checked for every endpoint. The endpoints come from Spring
 * MVC itself, so a new state-changing one fails here until it either names its audit actions or gets a written reason
 * why it has none. The AML service has the same check ({@code AmlAuditCoverageIT}). That each action is really written
 * is proven by {@link AuditTrailIT}, {@link AmlCaseActionAuditIT} and the modules' audit ITs.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditCoverageIT {

    /** What each endpoint can add to the trail. A GET is listed when reading is itself an action worth a record. */
    private static final Map<String, List<AuditAction>> AUDITED = Map.ofEntries(
            Map.entry("POST /api/v1/me/consents", List.of(AuditAction.CONSENT_RECORDED)),
            Map.entry("POST /api/v1/kyc/min", List.of(AuditAction.KYC_SUBMITTED, AuditAction.KYC_LEVEL_UPGRADED,
                    AuditAction.WALLET_CREATED)),
            Map.entry("POST /api/v1/kyc/full", List.of(AuditAction.KYC_SUBMITTED)),
            Map.entry("POST /api/v1/kyc/cases/{id}/documents", List.of(AuditAction.KYC_DOCUMENT_UPLOADED)),
            Map.entry("POST /api/v1/compliance/kyc-cases/{id}/verify", List.of(AuditAction.KYC_CASE_VERIFY)),
            Map.entry("POST /api/v1/compliance/kyc-cases/{id}/approve", List.of(AuditAction.KYC_CASE_APPROVE,
                    AuditAction.KYC_LEVEL_UPGRADED)),
            Map.entry("POST /api/v1/compliance/kyc-cases/{id}/reject", List.of(AuditAction.KYC_CASE_REJECT)),
            Map.entry("POST /api/v1/compliance/kyc-cases/{id}/reveal", List.of(AuditAction.KYC_IDENTITY_REVEALED)),
            Map.entry("GET /api/v1/compliance/kyc-cases/{id}/documents/{docId}",
                    List.of(AuditAction.KYC_DOCUMENT_VIEW)),
            Map.entry("POST /api/v1/compliance/wallets/{id}/freeze", List.of(AuditAction.WALLET_FREEZE,
                    AuditAction.WALLET_FROZEN)),
            Map.entry("POST /api/v1/compliance/wallets/{id}/unfreeze", List.of(AuditAction.WALLET_UNFREEZE,
                    AuditAction.WALLET_UNFROZEN)),
            Map.entry("POST /api/v1/admin/reconciliation/run", List.of(AuditAction.RECONCILIATION_RUN)),
            Map.entry("POST /api/v1/transfers", List.of(AuditAction.TRANSFER_COMPLETED, AuditAction.TRANSFER_HELD)),
            Map.entry("POST /api/v1/compliance/transfers/{id}/approve", List.of(AuditAction.TRANSFER_APPROVE,
                    AuditAction.TRANSFER_COMPLETED)),
            Map.entry("POST /api/v1/compliance/transfers/{id}/reject", List.of(AuditAction.TRANSFER_REJECT)),
            Map.entry("POST /api/v1/webhooks/razorpay", List.of(AuditAction.TOPUP_CAPTURED)),
            Map.entry("POST /api/v1/me/data-export", List.of(AuditAction.DATA_EXPORT_REQUESTED)),
            Map.entry("POST /api/v1/me/erasure-request", List.of(AuditAction.PERSONAL_DATA_ERASED)));

    /** State-changing, not audited, and why. */
    private static final Map<String, String> EXEMPT = Map.of(
            "POST /api/v1/topups", "Creates an unpaid Razorpay order: no money, limit or status of the customer changes. "
                    + "The payment itself is audited as TOPUP_CAPTURED.");

    /** Written for actions that arrive over Kafka from risk-aml-service, not through an endpoint here. */
    private static final Set<AuditAction> FROM_AML = EnumSet.of(AuditAction.AML_CASE_ASSIGNED,
            AuditAction.AML_CASE_CLOSED, AuditAction.AML_CASE_ESCALATED, AuditAction.STR_REPORT_DOWNLOADED);

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    private final Map<String, HandlerMethod> endpoints = new TreeMap<>();

    @BeforeEach
    void discoverEndpoints() {
        handlerMapping.getHandlerMethods().forEach((info, handler) -> {
            Class<?> type = ClassUtils.getUserClass(handler.getBeanType());
            if (!type.getPackageName().startsWith("com.trustledger.core")
                    || type.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")) {
                return;
            }
            for (RequestMethod method : info.getMethodsCondition().getMethods()) {
                for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                    endpoints.put(method.name() + " " + pattern.replace("{version}", "1"), handler);
                }
            }
        });
    }

    @Test
    void everyStateChangingEndpointIsAuditedOrExemptForAReason() {
        Set<String> changing = new TreeSet<>(endpoints.keySet());
        changing.removeIf(key -> key.startsWith("GET "));
        assertThat(changing).isNotEmpty();

        Set<String> uncovered = new TreeSet<>(changing);
        uncovered.removeAll(AUDITED.keySet());
        uncovered.removeAll(EXEMPT.keySet());
        assertThat(uncovered).as("needs an audit action (AuditCoverageIT.AUDITED) or a written exemption").isEmpty();
        assertThat(endpoints.keySet()).as("endpoints that no longer exist").containsAll(AUDITED.keySet())
                .containsAll(EXEMPT.keySet());
        assertThat(AUDITED.keySet()).doesNotContainAnyElementsOf(EXEMPT.keySet());
    }

    @Test
    void anAuditedAnnotationAndThisListAgree() {
        endpoints.forEach((key, handler) -> {
            Audited annotation = handler.getMethodAnnotation(Audited.class);
            if (annotation != null) {
                assertThat(AUDITED.getOrDefault(key, List.of())).as(key)
                        .contains(AuditAction.valueOf(annotation.action()));
            }
        });
    }

    @Test
    void everyAuditActionHasASource() {
        Set<AuditAction> written = EnumSet.copyOf(FROM_AML);
        AUDITED.values().forEach(written::addAll);
        assertThat(written).isEqualTo(EnumSet.allOf(AuditAction.class));
    }
}
