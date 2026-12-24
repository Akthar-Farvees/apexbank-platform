#!/usr/bin/env bash
# Usage: scripts/cd-deploy.sh find|verify|deploy|summary      (the steps of .github/workflows/cd.yml, docs/ci/cd.md)
#   find     which services have an image tagged REVISION in GHCR, and its digest. Writes any=true|false.
#   verify   cosign verify of each of those digests
#   deploy   a new task definition revision per service with only the image changed, then waits until stable
#   summary  what was deployed and the golden path result, for the job summary
#
#   REVISION      the commit that CI tested (full SHA)
#   OWNER         repository owner (any case)          find
#   REPOSITORY    owner/repo, as in the certificate    verify
#   GOLDEN_PATH   outcome of the golden path step      summary
#   RUNNER_TEMP, GITHUB_OUTPUT, GITHUB_STEP_SUMMARY    set by Actions
# Needs docker (logged in to ghcr.io), and for verify cosign, for deploy the AWS CLI (signed in) and jq.
set -euo pipefail

: "${REVISION:?REVISION is required}"
: "${RUNNER_TEMP:?RUNNER_TEMP is required}"
[[ $REVISION =~ ^[0-9a-f]{40}$ ]] || { echo "::error::REVISION must be a full commit SHA" >&2; exit 2; }

cluster=apexbank
# The order of deployment: the services that are called first, the gateway last
services=(identity-service notification-service customer-service payment-service loan-service api-gateway)

images=$RUNNER_TEMP/cd-images     # "<service> <image>@<digest>", in deployment order
deployed=$RUNNER_TEMP/cd-deployed # "<service> <image>@<digest> <revision>"
summary=${GITHUB_STEP_SUMMARY:-/dev/null}

find_images() {
  : "${OWNER:?OWNER is required}"
  local service tag digest error
  : > "$images"
  for service in "${services[@]}"; do
    tag="ghcr.io/${OWNER,,}/apexbank-$service:$REVISION"
    if digest=$(docker buildx imagetools inspect --format '{{ .Manifest.Digest }}' "$tag" 2> "$RUNNER_TEMP/cd-error"); then
      [[ $digest =~ ^sha256:[0-9a-f]{64}$ ]] || { echo "::error::$tag: unexpected digest '$digest'" >&2; exit 1; }
      echo "$service ${tag%:*}@$digest" >> "$images"
    else
      # Only "no such tag" means not published. A registry or login error must not look like that.
      error=$(<"$RUNNER_TEMP/cd-error")
      [[ $error == *"not found"* || $error == *"manifest unknown"* ]] \
        || { echo "::error::Cannot look up $tag: $error" >&2; exit 1; }
    fi
  done

  if [[ -s $images ]]; then
    cat "$images"
    echo "any=true" >> "$GITHUB_OUTPUT"
  else
    echo "nothing to deploy"
    # shellcheck disable=SC2016  # the backticks are Markdown
    printf '### Deployment\n\nCommit `%s`: nothing to deploy (CI published no image for it).\n' "$REVISION" >> "$summary"
    echo "any=false" >> "$GITHUB_OUTPUT"
  fi
}

verify_images() {
  : "${REPOSITORY:?REPOSITORY is required}"
  local service ref
  while read -r service ref; do
    echo "## $service"
    # Signed by ci.yml on main, in a run for this very commit
    cosign verify \
      --certificate-identity "https://github.com/$REPOSITORY/.github/workflows/ci.yml@refs/heads/main" \
      --certificate-oidc-issuer https://token.actions.githubusercontent.com \
      --certificate-github-workflow-sha "$REVISION" \
      "$ref" > /dev/null
  done < "$images"
}

deploy_services() {
  local service ref current new attempt actual failed=0
  local -a names=() revisions=()
  : > "$deployed"

  while read -r service ref; do
    current=$(aws ecs describe-services --cluster "$cluster" --services "$service" \
      --query 'services[0].taskDefinition' --output text)
    # Keep everything but the image, tags included; drop the fields that only AWS sets
    aws ecs describe-task-definition --task-definition "$current" --include TAGS --output json \
      | jq --arg name "$service" --arg image "$ref" '
          (.tags // []) as $tags | .taskDefinition
          | if ([.containerDefinitions[] | select(.name == $name)] | length) != 1
          then error("no single container named \($name)") else . end
          | (.containerDefinitions[] | select(.name == $name) | .image) = $image
          | del(.taskDefinitionArn, .revision, .status, .requiresAttributes, .compatibilities,
                .registeredAt, .registeredBy, .deregisteredAt)
          # AWS refuses an empty tag list
          | if ($tags | length) > 0 then .tags = $tags else . end' > "$RUNNER_TEMP/cd-task-definition.json"
    new=$(aws ecs register-task-definition --cli-input-json "file://$RUNNER_TEMP/cd-task-definition.json" \
      --query 'taskDefinition.taskDefinitionArn' --output text)
    aws ecs update-service --cluster "$cluster" --service "$service" --task-definition "$new" \
      --query 'service.serviceName' --output text
    # family:revision only: the ARN holds the account ID
    echo "$service $ref ${new##*/}" >> "$deployed"
    names+=("$service")
    revisions+=("$new")
  done < "$images"

  # One waiter gives up after 10 minutes, which a slow start or a rollback can exceed
  for attempt in 1 2 3; do
    aws ecs wait services-stable --cluster "$cluster" --services "${names[@]}" && break
    echo "not stable yet (wait $attempt of 3)"
    (( attempt < 3 )) || { echo "::error::The services did not become stable" >&2; exit 1; }
  done

  # A service that the circuit breaker rolled back is stable too, on its old revision
  for i in "${!names[@]}"; do
    actual=$(aws ecs describe-services --cluster "$cluster" --services "${names[$i]}" \
      --query 'services[0].taskDefinition' --output text)
    if [[ $actual != "${revisions[$i]}" ]]; then
      echo "::error::${names[$i]} was rolled back to ${actual##*/}" >&2
      # shellcheck disable=SC2016  # the backticks are Markdown
      printf -- '- `%s` was **rolled back** to `%s`\n' "${names[$i]}" "${actual##*/}" >> "$summary"
      failed=1
    fi
  done
  return "$failed"
}

write_summary() {
  local service ref revision result
  case ${GOLDEN_PATH:-} in
    success) result=passed ;;
    failure) result=failed ;;
    *) result="not run" ;;
  esac
  {
    echo "### Deployment"
    echo
    echo "- Commit: \`$REVISION\`"
    echo "- Golden path: **$result**"
    echo "- Services updated:"
    if [[ -s $deployed ]]; then
      while read -r service ref revision; do
        echo "  - \`$service\`: \`$ref\` (\`$revision\`)"
      done < "$deployed"
    else
      echo "  - none"
    fi
  } >> "$summary"
}

case ${1:-} in
  find) find_images ;;
  verify) verify_images ;;
  deploy) deploy_services ;;
  summary) write_summary ;;
  *) echo "usage: $0 find|verify|deploy|summary" >&2; exit 2 ;;
esac
