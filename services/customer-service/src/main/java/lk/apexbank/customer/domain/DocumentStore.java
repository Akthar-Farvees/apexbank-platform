package lk.apexbank.customer.domain;

import java.io.InputStream;
import java.util.UUID;

/**
 * Where KYC documents are kept. No endpoint accepts a document yet, so nothing calls this; the S3
 * implementation and the upload arrive in Phase 5.
 */
public interface DocumentStore {

    /** @return the key under which the document can be found again */
    String store(UUID customerId, DocumentType type, String contentType, InputStream content);
}
