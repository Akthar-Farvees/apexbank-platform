package lk.apexbank.customer.api;

import java.util.UUID;
import lk.apexbank.common.error.ForbiddenException;
import lk.apexbank.common.security.CurrentUser;
import lk.apexbank.common.security.OwnershipGuard;
import lk.apexbank.common.security.Subjects;
import lk.apexbank.customer.api.dto.CustomerSummary;
import lk.apexbank.customer.domain.Customer;
import lk.apexbank.customer.domain.CustomerService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** For loan-service, which forwards the user's own token. No service token is accepted. */
@RestController
public class InternalCustomerController {

    private final CustomerService customers;
    private final CurrentUser currentUser;
    private final OwnershipGuard ownership;

    public InternalCustomerController(CustomerService customers, CurrentUser currentUser, OwnershipGuard ownership) {
        this.customers = customers;
        this.currentUser = currentUser;
        this.ownership = ownership;
    }

    @GetMapping("/internal/v1/customers/{customerId}")
    CustomerSummary summary(@PathVariable UUID customerId) {
        if (Subjects.isService(currentUser.subject())) {
            throw new ForbiddenException("A user token is required");
        }
        // Checked before the lookup, so another customer's existence is not revealed.
        ownership.requireOwner(customerId);
        Customer customer = customers.profile(customerId);
        return new CustomerSummary(customer.getCustomerId(), customer.getFullName(), customer.getKycStatus());
    }
}
