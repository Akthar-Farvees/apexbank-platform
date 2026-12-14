package lk.apexbank.payment.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lk.apexbank.common.security.CurrentUser;
import lk.apexbank.payment.api.dto.TransactionPage;
import lk.apexbank.payment.api.dto.WalletResponse;
import lk.apexbank.payment.domain.WalletService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own wallet: the customer is always the token's {@code sub}. */
@RestController
public class WalletController {

    /** Above this, the row offset no longer fits in an int. */
    private static final int MAX_PAGE = Integer.MAX_VALUE / 100;

    private final WalletService wallets;
    private final CurrentUser currentUser;

    public WalletController(WalletService wallets, CurrentUser currentUser) {
        this.wallets = wallets;
        this.currentUser = currentUser;
    }

    @GetMapping("/api/v1/wallets/me")
    WalletResponse mine() {
        return WalletResponse.of(wallets.getOrCreate(currentUser.userId()));
    }

    @GetMapping("/api/v1/wallets/me/transactions")
    TransactionPage history(@RequestParam(defaultValue = "0") @Min(0) @Max(MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return TransactionPage.of(wallets.history(currentUser.userId(), page, size));
    }
}
