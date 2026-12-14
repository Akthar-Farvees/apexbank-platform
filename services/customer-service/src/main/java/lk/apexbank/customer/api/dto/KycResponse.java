package lk.apexbank.customer.api.dto;

import java.util.UUID;
import lk.apexbank.customer.domain.KycStatus;

public record KycResponse(UUID customerId, KycStatus kycStatus) {
}
