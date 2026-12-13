package lk.apexbank.identity.api;

import lk.apexbank.identity.api.dto.TokenResponse;
import lk.apexbank.identity.domain.TokenService;
import lk.apexbank.identity.security.ServiceClientRegistry;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller has already been authenticated by HTTP Basic. */
@RestController
public class ServiceTokenController {

    private final ServiceClientRegistry clients;
    private final TokenService tokens;

    public ServiceTokenController(ServiceClientRegistry clients, TokenService tokens) {
        this.clients = clients;
        this.tokens = tokens;
    }

    @PostMapping("/internal/v1/service-tokens")
    TokenResponse create(Authentication client) {
        var registered = clients.find(client.getName()).orElseThrow();
        return TokenResponse.bearer(tokens.serviceToken(client.getName(), registered.scopes()));
    }
}
