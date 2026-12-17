- **Hardware Profile:** mid_profile
- **Machine Specs:** 16 vCPUs, 94GB RAM; CPU=QEMU Virtual CPU version 2.5+; cores=16; threads=16; visible RAM=94GiB; disk=3935GiB; free=1236GiB; environment=k3s version v1.34.5+k3s1 (c2661bc1); kernel=Linux 6.12.117+deb13-amd64

The performance metrics in this table were measured against an SLA of 1000 ms.

| ID | Endpoint | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | /network/status | 4 | 12 | 17 | 0 | 0.00% | 357.96 |
| 2 | /account/balance | 125 | 691 | 868 | 0 | 0.00% | 274.20 |
| 3 | /account/coins | 125 | 628 | 877 | 0 | 0.00% | 313.95 |
| 4 | /block | 125 | 766 | 972 | 0 | 0.00% | 260.85 |
| 5 | /block/transaction | 125 | 597 | 796 | 0 | 0.00% | 337.28 |
| 6 | /search/transactions (by hash) | 4 | 13 | 18 | 0 | 0.00% | 363.74 |
| 7 | /search/transactions (by address) | 12 | 812 | 944 | 0 | 0.00% | 19.80 |
| 8 | /construction/metadata | 4 | 12 | 17 | 0 | 0.00% | 401.95 |
