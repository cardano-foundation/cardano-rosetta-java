- **Hardware Profile:** mid_profile
- **Machine Specs:** 8 vCPUs, 47GB RAM; CPU=QEMU Virtual CPU version 2.5+; cores=8; threads=8; visible RAM=47GiB; disk=3936GiB; free=1663GiB; environment=Docker Compose 5.0.0; kernel=Linux 6.12.57+deb13-amd64

The performance metrics in this table were measured against an SLA of 1000 ms.

| ID | Endpoint | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | /network/status | 125 | 58 | 72 | 0 | 0.00% | 3661.27 |
| 2 | /account/balance | 100 | 666 | 854 | 0 | 0.00% | 257.27 |
| 3 | /account/coins | 100 | 596 | 732 | 0 | 0.00% | 278.61 |
| 4 | /block | 150 | 623 | 771 | 0 | 0.00% | 405.18 |
| 5 | /block/transaction | 175 | 654 | 812 | 0 | 0.00% | 455.96 |
| 6 | /search/transactions (by hash) | 150 | 140 | 180 | 0 | 0.00% | 1926.06 |
| 7 | /search/transactions (by address) | 16 | 689 | 773 | 0 | 0.00% | 29.06 |
| 8 | /construction/metadata | 500 | 342 | 488 | 0 | 0.00% | 7057.78 |
