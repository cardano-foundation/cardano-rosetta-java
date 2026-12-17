- **Hardware Profile:** mid_profile
- **Machine Specs:** 16 vCPUs, 94GB RAM; CPU=QEMU Virtual CPU version 2.5+; cores=16; threads=16; visible RAM=94GiB; disk=3935GiB; free=1113GiB; environment=k3s version v1.34.5+k3s1 (c2661bc1); kernel=Linux 6.12.111+deb13-amd64

The performance metrics in this table were measured against an SLA of 1000 ms.

| ID | Endpoint | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | /network/status | 4 | 15 | 22 | 0 | 0.00% | 354.09 |
| 2 | /account/balance | 96 | 810 | 948 | 0 | 0.00% | 175.70 |
| 3 | /account/coins | 96 | 806 | 991 | 0 | 0.00% | 182.23 |
| 4 | /block | 68 | 588 | 718 | 0 | 0.00% | 176.80 |
| 5 | /block/transaction | 100 | 666 | 880 | 0 | 0.00% | 241.13 |
| 6 | /search/transactions (by hash) | 4 | 14 | 20 | 0 | 0.00% | 351.53 |
| 7 | /search/transactions (by address) | 8 | 747 | 858 | 0 | 0.00% | 14.68 |
| 8 | /construction/metadata | 4 | 13 | 18 | 0 | 0.00% | 375.21 |
