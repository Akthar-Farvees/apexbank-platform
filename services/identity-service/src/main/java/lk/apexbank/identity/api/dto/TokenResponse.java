package lk.apexbank.identity.api.dto;

import lk.apexbank.identity.domain.IssuedToken;

public record TokenResponse(String accessToken, String tokenType, long expiresIn) {

    public static TokenResponse bearer(IssuedToken token) {
        return new TokenResponse(token.value(), "Bearer", token.expiresInSeconds());
    }

    @Override
    public String toString() {
        return "TokenResponse[redacted]";
    }
}
