package lk.apexbank.identity.api;

import com.nimbusds.jose.jwk.JWKSet;
import java.util.Map;
import lk.apexbank.identity.security.JwtKeyProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class JwksController {

    private final Map<String, Object> publicKeys;

    public JwksController(JwtKeyProvider keys) {
        this.publicKeys = new JWKSet(keys.publicJwk()).toJSONObject();
    }

    @GetMapping("/.well-known/jwks.json")
    Map<String, Object> jwks() {
        return publicKeys;
    }
}
