package lk.apexbank.identity.api;

import jakarta.validation.Valid;
import lk.apexbank.identity.api.dto.LoginRequest;
import lk.apexbank.identity.api.dto.RegisterRequest;
import lk.apexbank.identity.api.dto.RegisterResponse;
import lk.apexbank.identity.api.dto.TokenResponse;
import lk.apexbank.identity.domain.LoginService;
import lk.apexbank.identity.domain.RegistrationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final RegistrationService registration;
    private final LoginService login;

    public AuthController(RegistrationService registration, LoginService login) {
        this.registration = registration;
        this.login = login;
    }

    /** No {@code Location} header: the contract has no endpoint that reads a user. */
    @PostMapping("/register")
    ResponseEntity<RegisterResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(new RegisterResponse(
                registration.register(request.email(), request.password(), request.fullName())));
    }

    @PostMapping("/login")
    TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return TokenResponse.bearer(login.login(request.email(), request.password()));
    }
}
