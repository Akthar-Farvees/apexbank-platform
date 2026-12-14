package lk.apexbank.notification.api;

import jakarta.validation.Valid;
import lk.apexbank.notification.api.dto.NotificationRequest;
import lk.apexbank.notification.api.dto.NotificationResponse;
import lk.apexbank.notification.domain.NotificationService;
import lk.apexbank.notification.domain.NotificationType;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** For loan-service and payment-service. Access is decided by the security filter chain. */
@RestController
public class InternalNotificationController {

    private final NotificationService notifications;

    public InternalNotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    /** A repeat delivery answers 201 with the original, so a retry cannot tell the difference. */
    @PostMapping("/internal/v1/notifications")
    @ResponseStatus(HttpStatus.CREATED)
    NotificationResponse create(@Valid @RequestBody NotificationRequest request) {
        return NotificationResponse.of(notifications.deliver(request.customerId(),
                NotificationType.valueOf(request.type()), request.title(), request.message(), request.referenceId()));
    }
}
