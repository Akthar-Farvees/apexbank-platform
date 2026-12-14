package lk.apexbank.notification.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lk.apexbank.common.security.CurrentUser;
import lk.apexbank.notification.api.dto.NotificationPage;
import lk.apexbank.notification.domain.NotificationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own notifications: the customer is always the token's {@code sub}. */
@RestController
public class NotificationController {

    /** Above this, the row offset no longer fits in an int. */
    private static final int MAX_PAGE = Integer.MAX_VALUE / 100;

    private final NotificationService notifications;
    private final CurrentUser currentUser;

    public NotificationController(NotificationService notifications, CurrentUser currentUser) {
        this.notifications = notifications;
        this.currentUser = currentUser;
    }

    @GetMapping("/api/v1/notifications/me")
    NotificationPage mine(@RequestParam(defaultValue = "0") @Min(0) @Max(MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return NotificationPage.of(notifications.newestFor(currentUser.userId(), page, size));
    }
}
