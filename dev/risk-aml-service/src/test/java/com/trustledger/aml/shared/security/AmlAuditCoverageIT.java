package com.trustledger.aml.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.trustledger.aml.TestcontainersConfiguration;
import com.trustledger.aml.cases.domain.CaseActionType;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * FR-A-1: every state-changing endpoint of the AML service is audited. The endpoints come from Spring MVC itself, so a
 * new one fails here until someone names the action it records (core-app has the same check, {@code AuditCoverageIT}).
 * That each action is really written is {@code CaseActionPublishingIT}'s job.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AmlAuditCoverageIT {

    /** The STR download is a GET, but taking a report about a customer out of the system is an action to audit. */
    private static final Map<String, CaseActionType> AUDITED = Map.of(
            "POST /api/v1/aml/cases/{id}/assign", CaseActionType.ASSIGNED,
            "POST /api/v1/aml/cases/{id}/close", CaseActionType.CLOSED_FALSE_POSITIVE,
            "POST /api/v1/aml/cases/{id}/escalate", CaseActionType.ESCALATED,
            "GET /api/v1/aml/cases/{id}/str-report", CaseActionType.STR_DOWNLOADED);

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    @Test
    void everyStateChangingEndpointNamesItsAuditAction() {
        Set<String> all = new TreeSet<>();
        Set<String> changing = new TreeSet<>();
        handlerMapping.getHandlerMethods().forEach((info, handler) -> {
            var source = handler.getBeanType().getProtectionDomain().getCodeSource();
            if (!handler.getBeanType().getPackageName().startsWith("com.trustledger.aml")
                    || source.getLocation().getPath().contains("test-classes")) {
                return;
            }
            for (RequestMethod method : info.getMethodsCondition().getMethods()) {
                for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                    String key = method.name() + " " + pattern.replace("{version}", "1");
                    all.add(key);
                    if (method != RequestMethod.GET) {
                        changing.add(key);
                    }
                }
            }
        });

        assertThat(changing).isNotEmpty();
        assertThat(AUDITED.keySet()).as("a new state-changing endpoint needs an audit action").containsAll(changing);
        assertThat(all).as("endpoints that no longer exist").containsAll(AUDITED.keySet());
        assertThat(EnumSet.copyOf(AUDITED.values())).isEqualTo(EnumSet.allOf(CaseActionType.class));
    }
}
