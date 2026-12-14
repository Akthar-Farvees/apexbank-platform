package lk.apexbank.loan.client;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.math.BigDecimal;
import java.util.UUID;
import lk.apexbank.common.client.OutboundHeadersInterceptor;
import lk.apexbank.common.client.ServiceTokenClient;
import lk.apexbank.common.money.Money;
import lk.apexbank.common.util.Masking;
import lk.apexbank.loan.config.LoanProperties;
import lk.apexbank.loan.domain.PaymentClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * {@code POST /internal/v1/disbursements}, always with loan-service's own token. The Idempotency-Key is the
 * loan's, so that every attempt, from the request or the job, pays at most once.
 */
public class RestPaymentClient implements PaymentClient {

    private static final Logger log = LoggerFactory.getLogger(RestPaymentClient.class);

    private final RestClient restClient;
    private final ResilientCall resilience;
    private final ServiceTokenClient tokens;

    public RestPaymentClient(String baseUrl, LoanProperties.Calls settings, ResilientCall resilience,
            ServiceTokenClient tokens) {
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(ResilientCall.requestFactory(settings.connectTimeout(), settings.readTimeout()))
                .requestInterceptor(new OutboundHeadersInterceptor())
                .build();
        this.resilience = resilience;
        this.tokens = tokens;
    }

    @Override
    public boolean disburse(UUID loanId, UUID customerId, BigDecimal amount) {
        try {
            // Set explicitly, so the interceptor cannot put the customer's token here.
            String token = tokens.token();
            ResponseEntity<Void> response = resilience.execute(() -> restClient.post()
                    .uri("/internal/v1/disbursements")
                    .headers(headers -> {
                        headers.setBearerAuth(token);
                        headers.set("Idempotency-Key", "loan-" + loanId);
                    })
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new DisbursementCommand(loanId, customerId, amount, Money.CURRENCY))
                    .retrieve()
                    .toBodilessEntity());
            if (response.getStatusCode().value() == HttpStatus.CREATED.value()) {
                return true;
            }
            log.warn("Disbursement unconfirmed loanId={} status={}", Masking.id(loanId),
                    response.getStatusCode().value());
        } catch (HttpClientErrorException.Conflict ex) {
            log.warn("Disbursement deferred loanId={}: the wallet is busy", Masking.id(loanId));
        } catch (HttpClientErrorException ex) {
            // Trying again will not help by itself: someone has to look. Phase 6 alarms on this line.
            log.error("Disbursement refused loanId={} status={} errorCode={}", Masking.id(loanId),
                    ex.getStatusCode().value(), errorCode(ex));
        } catch (CallNotPermittedException ex) {
            log.warn("Disbursement deferred loanId={}: payment-service circuit is open", Masking.id(loanId));
        } catch (RuntimeException ex) {
            log.warn("Disbursement failed loanId={} cause={}", Masking.id(loanId), ex.getClass().getSimpleName());
        }
        return false;
    }

    /** Only the code is taken from the body, and only if it looks like one. */
    private static String errorCode(HttpClientErrorException ex) {
        try {
            Problem problem = ex.getResponseBodyAs(Problem.class);
            if (problem != null && problem.errorCode() != null && problem.errorCode().matches("[A-Z_]{1,50}")) {
                return problem.errorCode();
            }
        } catch (RuntimeException unreadable) {
            log.debug("The refusal had no readable body");
        }
        return "UNKNOWN";
    }

    private record Problem(String errorCode) {
    }

    record DisbursementCommand(UUID loanId, UUID customerId, BigDecimal amount, String currency) {

        /** Without the amount and IDs. */
        @Override
        public String toString() {
            return "DisbursementCommand";
        }
    }
}
