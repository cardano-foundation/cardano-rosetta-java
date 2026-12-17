- **Hardware Profile:** mid_profile
- **Machine Specs:** 8 vCPUs, 47GB RAM; CPU=QEMU Virtual CPU version 2.5+; cores=8; threads=8; visible RAM=47GiB; disk=3936GiB; free=1689GiB; environment=Docker Compose 5.0.0; kernel=Linux 6.12.57+deb13-amd64

The performance metrics in this table were measured against an SLA of 1000 ms.

| ID | Endpoint | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | /network/status | 125 | 58 | 71 | 0 | 0.00% | 3628.08 |
| 2 | /account/balance | 100 | 662 | 809 | 0 | 0.00% | 252.44 |
| 3 | /account/coins | 100 | 675 | 839 | 0 | 0.00% | 259.36 |
| 4 | /block | 150 | 611 | 758 | 0 | 0.00% | 417.84 |
| 5 | /block/transaction | 175 | 632 | 779 | 0 | 0.00% | 471.76 |
| 6 | /search/transactions (by hash) | 150 | 142 | 187 | 0 | 0.00% | 1980.52 |
| 7 | /search/transactions (by address) | 20 | 858 | 999 | 0 | 0.00% | 30.28 |
| 8 | /construction/metadata | 500 | 324 | 543 | 0 | 0.00% | 7883.45 |
