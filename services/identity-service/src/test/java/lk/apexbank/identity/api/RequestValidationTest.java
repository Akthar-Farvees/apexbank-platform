package lk.apexbank.identity.api;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.util.List;
import lk.apexbank.identity.api.dto.LoginRequest;
import lk.apexbank.identity.api.dto.RegisterRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @ParameterizedTest
    @ValueSource(strings = {
            "Aa1ක" + "කකකකකකකකකකකකකකකකකකකකකකක", // Sinhala: 3 bytes each
            "Aa1😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀" // emoji: 4 bytes each
    })
    void rejectsPasswordUnder72CharactersButOver72Bytes(String password) {
        assertThat(password.length()).isLessThan(72);
        assertThat(password.getBytes(StandardCharsets.UTF_8).length).isGreaterThan(72);

        assertThat(messages(register(password))).containsExactly("must be at most 72 bytes in UTF-8");
        assertThat(messages(new LoginRequest("a@example.com", password)))
                .containsExactly("must be at most 72 bytes in UTF-8");
    }

    @Test
    void acceptsMultiByteAndAsciiPasswordsOfExactly72Bytes() {
        String sinhala = "Aa1" + "ක".repeat(23);
        assertThat(sinhala.getBytes(StandardCharsets.UTF_8)).hasSize(72);

        assertThat(messages(register(sinhala))).isEmpty();
        assertThat(messages(register("Aa1" + "x".repeat(69)))).isEmpty();
        assertThat(messages(register("Aa1" + "x".repeat(70)))).isNotEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Short1aaa", "alllowercase1", "ALLUPPERCASE1", "NoDigitsHere", "Aa1😀😀😀😀"})
    void rejectsWeakPasswords(String password) {
        assertThat(messages(register(password))).isNotEmpty();
    }

    @Test
    void rejectsControlCharactersAndBadEmail() {
        assertThat(messages(new RegisterRequest("a\u0000b@example.com", "Abcdefghi1", "A"))).isNotEmpty();
        assertThat(messages(new RegisterRequest("a@example.com", "Abcdefghi1", "A\nB"))).isNotEmpty();
        assertThat(messages(new RegisterRequest("not-an-email", "Abcdefghi1", "A"))).isNotEmpty();
    }

    @Test
    void neverPrintsPasswords() {
        assertThat(register("Abcdefghi1").toString()).doesNotContain("Abcdefghi1");
        assertThat(new LoginRequest("a@example.com", "Abcdefghi1").toString()).doesNotContain("Abcdefghi1");
    }

    private static RegisterRequest register(String password) {
        return new RegisterRequest("a@example.com", password, "Nimal Perera");
    }

    private List<String> messages(Object request) {
        return validator.validate(request).stream().map(v -> v.getMessage()).toList();
    }
}
