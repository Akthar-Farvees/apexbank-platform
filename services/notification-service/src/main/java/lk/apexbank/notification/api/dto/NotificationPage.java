package lk.apexbank.notification.api.dto;

import java.util.List;
import lk.apexbank.notification.domain.Notification;
import org.springframework.data.domain.Page;

public record NotificationPage(List<NotificationResponse> content, int page, int size, long totalElements,
        int totalPages) {

    public static NotificationPage of(Page<Notification> page) {
        return new NotificationPage(page.getContent().stream().map(NotificationResponse::of).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
