package lk.apexbank.customer.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.UUID;
import lk.apexbank.customer.domain.DocumentType;
import org.junit.jupiter.api.Test;

class NoOpDocumentStoreTest {

    @Test
    void returnsAKeyWithoutReadingTheContent() {
        UUID id = UUID.randomUUID();

        String key = new NoOpDocumentStore().store(id, DocumentType.NIC, "image/png", InputStream.nullInputStream());

        assertThat(key).isEqualTo("kyc/" + id + "/nic");
    }
}
