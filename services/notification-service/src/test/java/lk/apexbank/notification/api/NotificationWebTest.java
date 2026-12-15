package lk.apexbank.notification.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lk.apexbank.common.config.CommonSecurityAutoConfiguration;
import lk.apexbank.common.config.CommonWebAutoConfiguration;
import lk.apexbank.notification.domain.Notification;
import lk.apexbank.notification.domain.NotificationService;
import lk.apexbank.notification.domain.NotificationType;
import lk.apexbank.notification.security.NotificationSecurityConfig;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest
@ImportAutoConfiguration({CommonSecurityAutoConfiguration.class, CommonWebAutoConfiguration.class})
@Import(NotificationSecurityConfig.class)
class NotificationWebTest {

    private static final UUID ME = UUID.randomUUID();
    private static final UUID REFERENCE = UUID.randomUUID();
    private static final String REQUEST = """
            {"customerId":"%s","type":"LOAN_APPROVED","title":"Loan approved","message":"Approved.",
             "referenceId":"%s"}""".formatted(ME, REFERENCE);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private NotificationService notifications;

    @Test
    void storesForAServiceWithTheScope() throws Exception {
        when(notifications.deliver(ME, NotificationType.LOAN_APPROVED, "Loan approved", "Approved.", REFERENCE))
                .thenReturn(notification());

        send(create(REQUEST).with(service("notifications:send")))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.notificationId").isNotEmpty())
                .andExpect(jsonPath("$.type").value("LOAN_APPROVED"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-10T09:30:00Z"));
    }

    @Test
    void refusesEveryoneButAServiceWithTheScope() throws Exception {
        problem(send(create(REQUEST).with(user())), 403, "FORBIDDEN");
        // Not even a user token that somehow carries the scope.
        problem(send(create(REQUEST).with(jwt().jwt(t -> t.subject(ME.toString())
                .claim("scope", "notifications:send")))), 403, "FORBIDDEN");
        problem(send(create(REQUEST).with(service("payments:disburse"))), 403, "FORBIDDEN");
        // Refused before the body is looked at.
        problem(send(create("{}").with(user())), 403, "FORBIDDEN");
        problem(send(create(REQUEST)), 401, "UNAUTHENTICATED");
        verifyNoInteractions(notifications);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"customerId\":\"abc\",\"type\":\"LOAN_APPROVED\",\"title\":\"t\",\"message\":\"m\",\"referenceId\":\"abc\"}",
            "{\"customerId\":\"%1$s\",\"type\":\"OTHER\",\"title\":\"t\",\"message\":\"m\",\"referenceId\":\"%1$s\"}",
            "{\"customerId\":\"%1$s\",\"type\":0,\"title\":\"t\",\"message\":\"m\",\"referenceId\":\"%1$s\"}",
            "{\"customerId\":\"%1$s\",\"type\":\"LOAN_APPROVED\",\"title\":\" \",\"message\":\"m\",\"referenceId\":\"%1$s\"}",
            "{\"customerId\":\"%1$s\",\"type\":\"LOAN_APPROVED\",\"title\":\"t\",\"message\":\"\",\"referenceId\":\"%1$s\"}",
            "{\"customerId\":\"%1$s\",\"type\":\"LOAN_APPROVED\",\"title\":\"t\\u0000\",\"message\":\"m\",\"referenceId\":\"%1$s\"}",
            "{\"customerId\":\"%1$s\",\"type\":\"LOAN_APPROVED\",\"title\":\"t\",\"message\":\"m\",\"referenceId\":\"%1$s\",\"x\":1}"})
    void rejectsAnInvalidRequest(String body) throws Exception {
        problem(send(create(body.formatted(ME)).with(service("notifications:send"))), 400, "VALIDATION_FAILED");
        verifyNoInteractions(notifications);
    }

    @Test
    void rejectsATitleOrMessageThatIsTooLong() throws Exception {
        for (String body : List.of(REQUEST.replace("Loan approved", "t".repeat(121)),
                REQUEST.replace("Approved.", "m".repeat(501)))) {
            problem(send(create(body).with(service("notifications:send"))), 400, "VALIDATION_FAILED");
        }
    }

    @Test
    void listsOnlyTheCallersNotificationsWithPagingDefaults() throws Exception {
        when(notifications.newestFor(ME, 0, 20))
                .thenReturn(new PageImpl<>(List.of(notification()), PageRequest.of(0, 20), 1));

        send(get("/api/v1/notifications/me").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("Loan approved"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=0", "size=101", "page=abc", "page=2147483647"})
    void rejectsBadPaging(String query) throws Exception {
        problem(send(get("/api/v1/notifications/me?" + query).with(user())), 400, "VALIDATION_FAILED");
        verifyNoInteractions(notifications);
    }

    @Test
    void refusesMissingAndServiceTokensOnThePublicApi() throws Exception {
        problem(send(get("/api/v1/notifications/me")), 401, "UNAUTHENTICATED");
        problem(send(get("/api/v1/notifications/me").with(service("notifications:send"))), 401, "UNAUTHENTICATED");
        verifyNoInteractions(notifications);
        when(notifications.newestFor(any(), org.mockito.ArgumentMatchers.eq(0), org.mockito.ArgumentMatchers.eq(20)))
                .thenThrow(new IllegalStateException("must not leak"));
        problem(send(get("/api/v1/notifications/me").with(user())), 500, "INTERNAL_ERROR");
    }

    private static Notification notification() {
        return new Notification(UUID.randomUUID(), ME, NotificationType.LOAN_APPROVED, "Loan approved", "Approved.",
                REFERENCE, Instant.parse("2026-12-10T09:30:00Z"));
    }

    private static RequestPostProcessor user() {
        return jwt().jwt(token -> token.subject(ME.toString()));
    }

    private static RequestPostProcessor service(String scope) {
        // The authorities the real converter would derive from the scope claim.
        return jwt().jwt(token -> token.subject("svc:loan-service"))
                .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("SCOPE_" + scope));
    }

    private static MockHttpServletRequestBuilder create(String body) {
        return post("/internal/v1/notifications").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request);
    }

    private static void problem(ResultActions result, int status, String errorCode) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value(errorCode))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    void apiDescriptionIsRefusedWithoutATokenWhileDocsAreOff() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
    }

    /** The JSON description is opened to the local profile only; there is no Swagger UI to open any more. */
    @Nested
    @TestPropertySource(properties = "springdoc.api-docs.enabled=true")
    class ApiDocsEnabled {

        @Test
        void letsTheApiDescriptionThroughWithoutATokenWhenEnabled() throws Exception {
            // No springdoc controller in a web slice, so a request that gets past security is a 404, not a 401.
            mvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
        }

        @Test
        void stillRefusesTheRemovedSwaggerUiAndOtherPaths() throws Exception {
            mvc.perform(get("/swagger-ui.html")).andExpect(status().isUnauthorized());
            mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isUnauthorized());
        }
    }
}

