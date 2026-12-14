package lk.apexbank.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lk.apexbank.common.error.BusinessRuleException;
import org.junit.jupiter.api.Test;

class WalletTest {

    @Test
    void canBeEmptiedToTheLastCentButNoFurther() {
        Wallet wallet = new Wallet(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("10"), Instant.now());

        assertThatThrownBy(() -> wallet.debit(new BigDecimal("10.01"))).isInstanceOf(BusinessRuleException.class);
        assertThat(wallet.getBalance()).isEqualByComparingTo("10.00");
        wallet.debit(new BigDecimal("10.00"));
        wallet.credit(new BigDecimal("0.01"));

        assertThat(wallet.getBalance()).isEqualTo(new BigDecimal("0.01"));
    }

    @Test
    void holdsTheSystemWalletToTheSameFloor() {
        Wallet pool = new Wallet(Wallet.LOAN_POOL_ID, null, BigDecimal.ONE, Instant.now());

        assertThat(pool.getType()).isEqualTo(WalletType.SYSTEM);
        assertThatThrownBy(() -> pool.debit(new BigDecimal("1.01"))).isInstanceOf(BusinessRuleException.class);
    }
}
