package lk.apexbank.customer.api;

import jakarta.validation.Valid;
import lk.apexbank.common.security.CurrentUser;
import lk.apexbank.customer.api.dto.CustomerProfile;
import lk.apexbank.customer.api.dto.KycRequest;
import lk.apexbank.customer.api.dto.KycResponse;
import lk.apexbank.customer.api.dto.ProfileRequest;
import lk.apexbank.customer.domain.Customer;
import lk.apexbank.customer.domain.CustomerService;
import lk.apexbank.customer.domain.DocumentType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own profile: the customer is always the token's {@code sub}. */
@RestController
@RequestMapping("/api/v1/customers/me")
public class CustomerController {

    private final CustomerService customers;
    private final CurrentUser currentUser;

    public CustomerController(CustomerService customers, CurrentUser currentUser) {
        this.customers = customers;
        this.currentUser = currentUser;
    }

    @PutMapping
    CustomerProfile save(@Valid @RequestBody ProfileRequest request) {
        return CustomerProfile.of(customers.saveProfile(currentUser.userId(), request.fullName(), request.phone(),
                request.nic(), request.address()));
    }

    @GetMapping
    CustomerProfile get() {
        return CustomerProfile.of(customers.profile(currentUser.userId()));
    }

    @PostMapping("/kyc")
    KycResponse submitKyc(@Valid @RequestBody KycRequest request) {
        Customer customer = customers.submitKyc(currentUser.userId(),
                DocumentType.valueOf(request.documentType()), request.documentNumber());
        return new KycResponse(customer.getCustomerId(), customer.getKycStatus());
    }
}
