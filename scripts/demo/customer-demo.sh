C="docker compose -f deploy/local/docker-compose.yml --env-file deploy/local/.env"
$C up -d --build --wait
$C restart api-gateway && $C up -d --wait   # clears the in-memory rate limits

BASE=http://localhost:8080
PASSWORD='Demo-passw0rd-1'
JSON='Content-Type: application/json'
field() { sed -n "s/.*\"$1\":\"\([^\"]*\)\".*/\1/p"; }
signup() {   # $1 = email; prints an access token
  curl -sS -o /dev/null -H "$JSON" -d "{\"email\":\"$1\",\"password\":\"$PASSWORD\",\"fullName\":\"Demo\"}" $BASE/api/v1/auth/register
  curl -sS -H "$JSON" -d "{\"email\":\"$1\",\"password\":\"$PASSWORD\"}" $BASE/api/v1/auth/login | field accessToken
}
A=$(signup "a-$(date +%s)@example.com")
B=$(signup "b-$(date +%s)@example.com")
call() {   # $1 = token, then curl arguments
  local token=$1; shift
  curl -sS -w '  -> %{http_code}\n' -H "Authorization: Bearer $token" -H "$JSON" "$@"
}
ME=$BASE/api/v1/customers/me
RUN=$(date +%s)          # NICs are new on every run: a NIC can be verified only once
NIC_A="20$RUN"
NIC_B="19$RUN"

call "$A" -X PUT -d '{"fullName":"Nimal Perera","phone":"+94771234567","nic":"'$NIC_A'","address":"12 Temple Road, Nugegoda"}' $ME
call "$A" $ME
call "$A" -d '{"documentType":"NIC","documentNumber":"'$NIC_A'"}' $ME/kyc          # VERIFIED

call "$B" -d '{"documentType":"NIC","documentNumber":"'$NIC_B'"}' $ME/kyc        # 404, no profile yet
call "$B" -X PUT -d '{"fullName":"Kamala Silva","phone":"+94777654321","nic":"'$NIC_B'","address":"5 Lake Road, Kandy"}' $ME
call "$B" -d '{"documentType":"NIC","documentNumber":"'18$RUN'"}' $ME/kyc            # REJECTED, mismatch

# B takes A's NIC: REJECTED, with nothing to say that someone else holds it
call "$B" -X PUT -d '{"fullName":"Kamala Silva","phone":"+94777654321","nic":"'$NIC_A'","address":"5 Lake Road, Kandy"}' $ME
call "$B" -d '{"documentType":"NIC","documentNumber":"'$NIC_A'"}' $ME/kyc

# the internal endpoint: not routed by the gateway, so call it from inside the Compose network
A_ID=$(call "$A" $ME | field customerId)
internal() {
  docker run --rm --network apexbank_default curlimages/curl:8.24.0 -sS -w '  -> %{http_code}\n' \
    -H "Authorization: Bearer $1" http://customer-service:8082/internal/v1/customers/$A_ID
}
internal "$A"    # 200
internal "$B"    # 403
curl -sS -o /dev/null -w 'through the gateway -> %{http_code}\n' -H "Authorization: Bearer $A" $BASE/internal/v1/customers/$A_ID

echo "full NIC or phone numbers in the logs: $($C logs customer-service api-gateway | grep -cE "$NIC_A|$NIC_B|94771234567|94777654321")"
$C logs customer-service | grep -E 'Profile saved|KYC checked' | tail -4

$C logs postgres | grep -c 'DETAIL:'
$C down
