package lk.apexbank.customer.api.dto;

import java.util.UUID;
import lk.apexbank.customer.domain.KycStatus;

/** What other services may know about a customer. */
public record CustomerSummary(UUID customerId, String fullName, KycStatus kycStatus) {
}
