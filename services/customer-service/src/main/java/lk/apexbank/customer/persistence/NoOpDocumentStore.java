package lk.apexbank.customer.persistence;

import java.io.InputStream;
import java.util.UUID;
import lk.apexbank.customer.domain.DocumentStore;
import lk.apexbank.customer.domain.DocumentType;
import org.springframework.stereotype.Component;

/** Keeps nothing, and returns the key a real store would use. */
@Component
public class NoOpDocumentStore implements DocumentStore {

    @Override
    public String store(UUID customerId, DocumentType type, String contentType, InputStream content) {
        return "kyc/" + customerId + "/" + type.name().toLowerCase(java.util.Locale.ROOT);
    }
}
