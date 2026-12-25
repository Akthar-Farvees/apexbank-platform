# Disaster recovery

The AWS account type used by this project does not allow cross-Region features. **Everything about a second Region
here is design only:** it is not built and has not been tested.

RTO is how long the service may be down. RPO is how much recent data may be lost.

## What is deployed today

Region `ap-southeast-2`. One Single-AZ RDS instance with 1 day of automated backups, one task per service (Fargate
Spot by default) and one NAT instance for both AZs
([database.tf](../../infra/main/database.tf), [services.tf](../../infra/main/services.tf),
[network.tf](../../infra/main/network.tf)).

## Failures and targets

| Failure | Recovery | RPO target | RTO target | Today |
|---|---|---|---|---|
| A task fails | ECS starts a replacement | 0 | 5 minutes | Built. With one task, that service is down until the new one is healthy |
| An AZ fails | Multi-AZ RDS fails over to its standby; tasks restart in the other AZ | 0 | 5 minutes | **Not built:** RDS is Single-AZ, and losing the NAT instance's AZ cuts outbound traffic |
| The Region fails | Pilot light in a second Region | 5 minutes | 4 hours | Design only |
| Data deleted or corrupted by mistake | RDS point-in-time restore; S3 versioning | About 5 minutes (database), 0 (objects) | 1 hour | Built, within 1 day (database) and 30 days (objects) |

Limits of the last row:

- A point-in-time restore creates a **new** instance. The services must then be pointed at it.
- Writes made after the chosen time are lost from the restored copy and must be reconciled by hand.
- Automated backups go when the instance is deleted, and `terraform destroy` takes no final snapshot
  (`skip_final_snapshot = true`). This is a student setting; production needs deletion protection and a final snapshot.

Measured RTO / RPO: TBD (Task 5.1 restore test)

## Strategies

**Backup and restore.** Only backups are copied to the second Region. After a disaster, the infrastructure is created
with Terraform and the data restored. It is the cheapest and the slowest: hours of downtime, and the data lost is
everything since the last copied backup.

**Pilot light.** The data is replicated to the second Region all the time, but the application is not running there.
The database replica is on; compute is at zero until a failover creates or scales it. Downtime is tens of minutes to
hours, and the data lost is the replication lag.

**Warm standby.** A complete but small copy of the system runs in the second Region. A failover scales it up and moves
the traffic to it. It recovers in minutes, at the price of paying for a second running stack.

**Multi-site active-active.** Both Regions serve traffic at once. Downtime is close to zero, but it costs the most and
is the hardest: a ledger must not accept conflicting writes in two places, so it needs a single writer or a way to
resolve conflicts.

## Why pilot light

A ledger cannot be rebuilt from yesterday's backup, so backup and restore loses too much. Warm standby and
active-active pay for a second running stack, which this project's budget (25 USD a month) cannot carry. Pilot light
keeps the part that cannot be recreated, the data, and recreates the rest from Terraform. It still costs money: a
replica instance, storage and data transfer.

[plan.md](../../docs/plan.md) (Phase 5) describes a warm standby. Pilot light is the cheaper choice made here; warm
standby is the next step if 4 hours is too long.

The 4-hour and 5-minute targets do not meet the 99.99% availability target (about 53 minutes of downtime a year) or
RPO 0 across Regions. Cross-Region replication is asynchronous; making it synchronous would slow every payment.

## Preparation this design needs

- A cross-Region RDS read replica in `ap-southeast-1`.
- Secrets replicated to that Region, including the JWT keys, so that issued tokens stay valid.
- Cross-Region Replication for the archive bucket.
- A Terraform Region variable (`ap-southeast-2` is written into the code today), and a separate DR state bucket in the
  second Region, because the current state bucket is in the Region that may be lost.
- Container images need nothing: ECS pulls them from GHCR.

## Region failover

1. Confirm that the Region is down (AWS Health Dashboard) and that waiting would exceed the RTO. One person decides.
2. Stop writes to the old Region if it is partly reachable (set the services to zero tasks), so that there are never
   two writers.
3. Note the replica lag, then promote the read replica in `ap-southeast-1`. This cannot be undone.
4. Apply Terraform for the DR Region, using the DR state and the promoted database, not a new empty one.
5. Set the database address in the replicated secrets to the promoted instance. Keep the passwords and JWT keys.
6. Start the services and wait until all are healthy.
7. Point CloudFront at the DR load balancer. There is no custom domain, so there is no DNS failover.
8. Run the golden path and the ledger check ([check-ledger.sh](../../scripts/check-ledger.sh), adapted to reach RDS).
9. Reconcile payments made in the lost window, then tell users.
10. Record the measured times. Plan the return to `ap-southeast-2` as a second, scheduled migration.

Measured RTO / RPO: TBD (Task 5.1 restore test)
