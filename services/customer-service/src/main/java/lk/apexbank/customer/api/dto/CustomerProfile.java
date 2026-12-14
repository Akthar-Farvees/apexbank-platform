package lk.apexbank.customer.api.dto;

import java.util.UUID;
import lk.apexbank.common.util.Masking;
import lk.apexbank.customer.domain.Customer;
import lk.apexbank.customer.domain.KycStatus;

/** The owner's own profile, so NIC and phone are returned in full. */
public record CustomerProfile(UUID customerId, String fullName, String phone, String nic, String address,
        KycStatus kycStatus) {

    public static CustomerProfile of(Customer customer) {
        return new CustomerProfile(customer.getCustomerId(), customer.getFullName(), customer.getPhone(),
                customer.getNic(), customer.getAddress(), customer.getKycStatus());
    }

    @Override
    public String toString() {
        return "CustomerProfile[customerId=" + Masking.id(customerId) + ", kycStatus=" + kycStatus + "]";
    }
}
