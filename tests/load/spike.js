// Spike test: 30 virtual users against the public key set. See README.md in this folder.
import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = (__ENV.BASE_URL || '').replace(/\/$/, '');

export const options = {
    stages: [
        { duration: '1m', target: 30 },
        { duration: '3m', target: 30 },
        { duration: '1m', target: 0 },
    ],
    thresholds: {
        http_req_duration: ['p(95)<1000'],
        http_req_failed: ['rate<0.01'],
    },
    summaryTrendStats: ['avg', 'med', 'p(95)', 'max'],
};

export function setup() {
    if (!BASE_URL) {
        throw new Error('BASE_URL is required, e.g. -e BASE_URL=https://example.cloudfront.net');
    }
}

export default function () {
    // Public, not rate-limited, and it goes through the gateway to identity-service without touching a database.
    const response = http.get(`${BASE_URL}/.well-known/jwks.json`);
    check(response, { 'status is 200': (r) => r.status === 200 });
    sleep(0.1);
}
