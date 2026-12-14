package lk.apexbank.loan.client;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.UUID;
import lk.apexbank.common.client.OutboundHeadersInterceptor;
import lk.apexbank.common.error.DownstreamUnavailableException;
import lk.apexbank.loan.config.LoanProperties;
import lk.apexbank.loan.domain.CustomerClient;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** {@code GET /internal/v1/customers/{id}} with the customer's own token. */
public class RestCustomerClient implements CustomerClient {

    private final RestClient restClient;
    private final ResilientCall resilience;

    public RestCustomerClient(String baseUrl, LoanProperties.Calls settings, ResilientCall resilience) {
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(ResilientCall.requestFactory(settings.connectTimeout(), settings.readTimeout()))
                // Forwards the current request's token and correlation ID
                .requestInterceptor(new OutboundHeadersInterceptor())
                .build();
        this.resilience = resilience;
    }

    @Override
    public boolean isKycVerified(UUID customerId) {
        try {
            CustomerSummary summary = resilience.execute(() -> restClient.get()
                    .uri("/internal/v1/customers/{id}", customerId)
                    .retrieve()
                    .body(CustomerSummary.class));
            if (summary == null || summary.kycStatus() == null) {
                throw new DownstreamUnavailableException("Customer service gave no answer", null);
            }
            return "VERIFIED".equals(summary.kycStatus());
        } catch (HttpClientErrorException.NotFound ex) {
            return false;
        } catch (RestClientException | CallNotPermittedException ex) {
            throw new DownstreamUnavailableException("Customer service is unavailable", ex);
        }
    }

    /** Only the status is read; the rest is personal data. */
    private record CustomerSummary(String kycStatus) {
    }
}
