package lk.apexbank.customer.domain;

import java.time.Instant;
import java.util.UUID;
import lk.apexbank.common.error.NotFoundException;
import lk.apexbank.common.util.Masking;
import lk.apexbank.customer.persistence.CustomerRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CustomerService {

    private static final Logger log = LoggerFactory.getLogger(CustomerService.class);

    private static final String UNIQUE_VERIFIED_NIC = "uq_customer_verified_nic";

    private final CustomerRepository customers;
    private final KycVerifier verifier;
    private final TransactionTemplate transactions;

    public CustomerService(CustomerRepository customers, KycVerifier verifier,
            PlatformTransactionManager transactionManager) {
        this.customers = customers;
        this.verifier = verifier;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Transactional
    public Customer saveProfile(UUID customerId, String fullName, String phone, String nic, String address) {
        Instant now = Instant.now();
        customers.insertIfAbsent(customerId, fullName, phone, nic, address, now);
        Customer customer = customers.findForUpdate(customerId).orElseThrow();
        customer.update(fullName, phone, nic, address, now);
        log.info("Profile saved customerId={} nic={} phone={}", Masking.id(customerId), Masking.nic(nic),
                Masking.phone(phone));
        return customer;
    }

    @Transactional(readOnly = true)
    public Customer profile(UUID customerId) {
        return customers.findById(customerId).orElseThrow(CustomerService::noProfile);
    }

    /**
     * A NIC can be verified for one customer only. A second customer is rejected like any other failed
     * check, so that the answer does not reveal that the NIC is in use.
     */
    public Customer submitKyc(UUID customerId, DocumentType type, String documentNumber) {
        Customer customer;
        try {
            customer = transactions.execute(status -> {
                Customer locked = lock(customerId);
                KycStatus result = verifier.verify(type, documentNumber, locked.getNic());
                if (result == KycStatus.VERIFIED
                        && customers.isVerifiedForAnotherCustomer(locked.getNic(), customerId)) {
                    result = KycStatus.REJECTED;
                }
                locked.recordKyc(result, Instant.now());
                customers.flush();
                return locked;
            });
        } catch (DataIntegrityViolationException ex) {
            if (!isDuplicateVerifiedNic(ex)) {
                throw ex;
            }
            // Another customer verified the same NIC between the check and the write. The failed
            // transaction cannot be used again, so the rejection is recorded in a new one.
            customer = transactions.execute(status -> {
                Customer locked = lock(customerId);
                locked.recordKyc(KycStatus.REJECTED, Instant.now());
                return locked;
            });
        }
        log.info("KYC checked customerId={} documentType={} result={}", Masking.id(customerId), type,
                customer.getKycStatus());
        return customer;
    }

    private Customer lock(UUID customerId) {
        return customers.findForUpdate(customerId).orElseThrow(CustomerService::noProfile);
    }

    private static boolean isDuplicateVerifiedNic(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && UNIQUE_VERIFIED_NIC.equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }

    private static NotFoundException noProfile() {
        return new NotFoundException("Customer profile not found");
    }
}
