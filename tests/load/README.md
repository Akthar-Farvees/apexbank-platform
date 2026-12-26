# Load test

`spike.js` runs for 5 minutes: up to 30 virtual users over 1 minute, 3 minutes held, 1 minute down. It needs only
Docker. From the repository root:

```bash
docker run --rm -i -e BASE_URL=https://<your-cloudfront-name>.cloudfront.net grafana/k6:2.0.0 run - < tests/load/spike.js
```

Against the local Compose stack, add `--network host` and use `BASE_URL=http://localhost:8080`.

The summary shows `http_req_duration` p(95) and `http_req_failed` (the error rate). k6 exits non-zero when p95 is
1 s or more, or 1% or more of requests fail.

**Request used:** `GET /.well-known/jwks.json`. The gateway limits only login and register (5 a minute per client
IP) and authenticated requests (20 a second per user). This request is public and unauthenticated, so no limit
applies, and it passes through the gateway to identity-service without a database query.

Run it only against your own environment. A run sends up to about 300 requests a second.
