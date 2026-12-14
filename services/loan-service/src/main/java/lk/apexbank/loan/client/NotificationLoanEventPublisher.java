package lk.apexbank.loan.client;

import lk.apexbank.loan.domain.Decision;
import lk.apexbank.loan.domain.LoanDecided;
import lk.apexbank.loan.domain.LoanEventPublisher;
import org.springframework.stereotype.Component;

/** Turns a decision into a notification. LOAN_DISBURSED comes from payment-service. */
@Component
public class NotificationLoanEventPublisher implements LoanEventPublisher {

    private final NotificationClient notifications;

    public NotificationLoanEventPublisher(NotificationClient notifications) {
        this.notifications = notifications;
    }

    @Override
    public void loanDecided(LoanDecided event) {
        boolean approved = event.decision() == Decision.APPROVED;
        notifications.send(new NotificationClient.Notification(event.customerId(),
                approved ? "LOAN_APPROVED" : "LOAN_REJECTED",
                approved ? "Loan approved" : "Loan not approved",
                approved ? "Your loan application was approved." : "Your loan application was not approved.",
                event.loanId()));
    }
}
