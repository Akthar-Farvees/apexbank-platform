package lk.apexbank.common.testapp;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import java.util.UUID;
import lk.apexbank.common.error.BusinessRuleException;
import lk.apexbank.common.error.DownstreamUnavailableException;
import lk.apexbank.common.error.ErrorCode;
import lk.apexbank.common.security.CurrentUser;
import lk.apexbank.common.security.OwnershipGuard;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TestController {

    public record Body(@NotBlank String name) {
    }

    private final CurrentUser currentUser;
    private final OwnershipGuard ownershipGuard;

    public TestController(CurrentUser currentUser, OwnershipGuard ownershipGuard) {
        this.currentUser = currentUser;
        this.ownershipGuard = ownershipGuard;
    }

    @GetMapping("/api/v1/me")
    Map<String, Object> me() {
        return Map.of("userId", currentUser.userId(), "roles", currentUser.roles());
    }

    @GetMapping("/api/v1/owned/{ownerId}")
    String owned(@PathVariable UUID ownerId) {
        ownershipGuard.requireOwner(ownerId);
        return "ok";
    }

    @GetMapping("/internal/v1/whoami")
    String internal() {
        return currentUser.subject();
    }

    @PostMapping("/api/v1/items")
    String create(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Body body) {
        return body.name();
    }

    @GetMapping("/api/v1/items")
    int list(@RequestParam @Min(1) int size) {
        return size;
    }

    @GetMapping("/api/v1/header")
    String header(@RequestHeader("X-Other") String other) {
        return other;
    }

    @GetMapping("/api/v1/fail/{kind}")
    String fail(@PathVariable String kind) {
        switch (kind) {
            case "business" -> throw new BusinessRuleException(ErrorCode.INSUFFICIENT_FUNDS, "Not enough funds");
            case "downstream" -> throw new DownstreamUnavailableException("Payment service unavailable",
                    new IllegalStateException("internal-host:8084"));
            case "denied" -> throw new AccessDeniedException("internal reason");
            default -> throw new IllegalStateException("secret internal detail");
        }
    }
}
