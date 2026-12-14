package lk.apexbank.payment.client;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.UUID;
import lk.apexbank.common.money.Money;
import lk.apexbank.payment.domain.DisbursementCompleted;
import lk.apexbank.payment.domain.PaymentEventPublisher;
import lk.apexbank.payment.domain.TransferCompleted;
import org.springframework.stereotype.Component;

/** Turns completed movements of money into notifications. The payment note is never included. */
@Component
public class NotificationPaymentEventPublisher implements PaymentEventPublisher {

    private final NotificationClient notifications;

    public NotificationPaymentEventPublisher(NotificationClient notifications) {
        this.notifications = notifications;
    }

    @Override
    public void transferCompleted(TransferCompleted event) {
        send(event.senderCustomerId(), "PAYMENT_SENT", "Payment sent",
                "You sent " + format(event.amount()) + ".", event.paymentId());
        send(event.recipientCustomerId(), "PAYMENT_RECEIVED", "Payment received",
                "You received " + format(event.amount()) + ".", event.paymentId());
    }

    @Override
    public void disbursementCompleted(DisbursementCompleted event) {
        send(event.customerId(), "LOAN_DISBURSED", "Loan disbursed",
                format(event.amount()) + " was paid into your wallet.", event.disbursementId());
    }

    private void send(UUID customerId, String type, String title, String message, UUID referenceId) {
        notifications.send(new NotificationClient.Notification(customerId, type, title, message, referenceId));
    }

    private static String format(BigDecimal amount) {
        return Money.CURRENCY + " "
                + new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(amount);
    }
}
