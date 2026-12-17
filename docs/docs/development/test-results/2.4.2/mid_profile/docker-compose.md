- **Hardware Profile:** mid_profile
- **Machine Specs:** 8 vCPUs, 47GB RAM; CPU=QEMU Virtual CPU version 2.5+; cores=8; threads=8; visible RAM=47GiB; disk=3936GiB; free=1789GiB; environment=Docker Compose 5.6.1; kernel=Linux 6.12.113+deb13-amd64

The performance metrics in this table were measured against an SLA of 1000 ms.

| ID | Endpoint | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | /network/status | 125 | 55 | 69 | 0 | 0.00% | 3862.96 |
| 2 | /account/balance | 100 | 568 | 661 | 0 | 0.00% | 298.57 |
| 3 | /account/coins | 100 | 567 | 788 | 0 | 0.00% | 307.48 |
| 4 | /block | 175 | 672 | 911 | 150 | 0.60% | 420.12 |
| 5 | /block/transaction | 175 | 589 | 731 | 0 | 0.00% | 510.21 |
| 6 | /search/transactions (by hash) | 150 | 131 | 175 | 0 | 0.00% | 2092.01 |
| 7 | /search/transactions (by address) | 20 | 857 | 959 | 0 | 0.00% | 30.89 |
| 8 | /construction/metadata | 500 | 271 | 431 | 0 | 0.00% | 8238.84 |
