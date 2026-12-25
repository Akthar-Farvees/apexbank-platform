# Storage tiers

| Tier | Store | Data | When |
|---|---|---|---|
| Hot | RDS for PostgreSQL | Wallets, ledger, loans, customers | Live data |
| Cool | S3 Standard-IA | Monthly statements, audit exports | 30 days after the object is created |
| Archive | S3 Glacier Flexible Retrieval | Compliance records (the same objects) | 90 days after creation; deleted after 7 years |

The cool and archive tiers are one bucket, `apexbank-archive-<account id>`, with one lifecycle rule, `tiering`
([archive.tf](../../infra/bootstrap/archive.tf)). New objects start in S3 Standard.

**No service writes to the bucket yet.** The bucket and its rule are in place for statements and audit exports; the
audit trail is still in notification-service's database.

## Behaviour to know

- **Small objects stay in Standard.** By default S3 does not transition objects under 128 KB (the console test file was
  1 byte, so it will never move). They still expire. Bundle small records into larger files if they must be tiered.
- **Deletion takes 7 years plus 30 days.** The bucket is versioned, so at day 2555 the object gets a delete marker and
  becomes a noncurrent version, which is removed 30 days later.
- **An overwritten or deleted object can be recovered for 30 days only.**
- **Archived objects are not readable at once.** Glacier Flexible Retrieval needs a restore request first, which takes
  minutes to hours.
- **Not write-once.** There is no Object Lock, so an administrator can still delete records permanently.

The 7-year period is our assumption for the project; confirm it against ApexBank's record-keeping rules.
