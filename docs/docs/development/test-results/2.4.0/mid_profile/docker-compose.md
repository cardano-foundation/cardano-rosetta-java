- **Hardware Profile:** mid_profile
- **Machine Specs:** 8 vCPUs, 47GB RAM; CPU=QEMU Virtual CPU version 2.5+; cores=8; threads=8; visible RAM=47GiB; disk=3936GiB; free=2877GiB; environment=Docker Compose 5.0.0; kernel=Linux 6.12.57+deb13-amd64

The performance metrics in this table were measured against an SLA of 1000 ms.

| ID | Endpoint | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | /network/status | 125 | 56 | 70 | 0 | 0.00% | 3748.07 |
| 2 | /account/balance | 100 | 596 | 729 | 0 | 0.00% | 287.89 |
| 3 | /account/coins | 100 | 568 | 753 | 0 | 0.00% | 301.39 |
| 4 | /block | 175 | 713 | 995 | 150 | 0.63% | 395.54 |
| 5 | /block/transaction | 150 | 653 | 824 | 0 | 0.00% | 403.73 |
| 6 | /search/transactions (by hash) | 150 | 137 | 177 | 0 | 0.00% | 1994.85 |
| 7 | /search/transactions (by address) | 20 | 801 | 901 | 0 | 0.00% | 32.51 |
| 8 | /construction/metadata | 500 | 322 | 452 | 0 | 0.00% | 8352.09 |
