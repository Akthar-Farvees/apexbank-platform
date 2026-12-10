# ADR-0006: RS256 JWTs issued by identity-service and published through JWKS

- **Status:** Proposed
- **Date:** 2026-12-10

## Context

The gateway and every service must verify who is calling, without a session store and without calling identity-service on each request, which would add latency and a bottleneck during spikes.

## Decision Drivers

- Local token verification for sub-second latency
- Only one component able to create tokens
- Key rotation without redeploying every service
- Works on a laptop in Phase 1

## Considered Options

1. **RS256 tokens with a JWKS endpoint**
2. **HS256 with a shared secret**
3. **Amazon Cognito**

| | RS256 + JWKS | HS256 shared secret | Cognito |
|---|---|---|---|
| Who can create tokens | identity-service only | Every service holding the secret | Cognito only |
| Secret distribution | One private key | Same secret everywhere | None |
| Rotation | New `kid` in JWKS | Coordinated change everywhere | Managed |
| Effort | We build registration, login and lockout | Low | Low for features, needs AWS for local use |

## Decision Outcome

Chosen: **option 1**. Tokens carry `iss`, `aud`, `sub`, `roles`, `exp` and `jti` and last 15 minutes. The gateway and each service check signature, issuer, audience and expiry. Services also check that `sub` owns the resource.

**Future option:** sign with an asymmetric AWS KMS key so the private key never leaves KMS, at the cost of a KMS call per login.

## Account lockout trade-off

Five failed logins lock an account for 15 minutes. This slows password guessing, but **an attacker who knows a customer's email can deliberately lock them out**.

Mitigations:

- Login is limited to 5 requests per minute per client IP.
- The lock expires by itself after 15 minutes.
- A locked account gets the same `401 AUTH_FAILED` as a wrong password, so the lock does not reveal that the account exists.

Limits of these mitigations: one IP can still send the five attempts needed to lock one account, and repeat after each expiry. The limit is per IP and held in each gateway instance, so several instances or source addresses raise the effective rate. Behind a load balancer the client IP must be taken from a trusted header. Stronger controls for later: AWS WAF rate rules, progressive delays, or a CAPTCHA.

## Consequences

- An issued token cannot be revoked and stays valid until it expires, even if the account is then locked.
- There are no refresh tokens in this design, so users log in again after 15 minutes.
- We own password storage (BCrypt, strength 12) and login security that Cognito would otherwise provide.
- The Phase 1 key settings hold one key pair. Rotation without failed requests needs support for publishing two public keys.
