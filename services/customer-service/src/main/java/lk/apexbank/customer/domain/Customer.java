package lk.apexbank.customer.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A customer profile. The ID is the user's ID, the JWT {@code sub}. */
@Entity
@Table(name = "customer")
public class Customer {

    @Id
    @Column(name = "customer_id")
    private UUID customerId;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(nullable = false)
    private String phone;

    @Column(nullable = false)
    private String nic;

    @Column(nullable = false)
    private String address;

    @Enumerated(EnumType.STRING)
    @Column(name = "kyc_status", nullable = false)
    private KycStatus kycStatus;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Customer() {
    }

    public Customer(UUID customerId, String fullName, String phone, String nic, String address, Instant now) {
        this.customerId = customerId;
        this.fullName = fullName;
        this.phone = phone;
        this.nic = nic;
        this.address = address;
        this.kycStatus = KycStatus.NOT_SUBMITTED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** A KYC result belongs to the NIC it was checked against, so changing the NIC discards it. */
    public void update(String newFullName, String newPhone, String newNic, String newAddress, Instant now) {
        if (!NicNumbers.same(nic, newNic)) {
            kycStatus = KycStatus.NOT_SUBMITTED;
        }
        fullName = newFullName;
        phone = newPhone;
        nic = newNic;
        address = newAddress;
        updatedAt = now;
    }

    public void recordKyc(KycStatus result, Instant now) {
        kycStatus = result;
        updatedAt = now;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPhone() {
        return phone;
    }

    public String getNic() {
        return nic;
    }

    public String getAddress() {
        return address;
    }

    public KycStatus getKycStatus() {
        return kycStatus;
    }
}
