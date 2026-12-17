- **Hardware Profile:** mid_profile
- **Machine Specs:** 8 vCPUs, 47GB RAM; CPU=QEMU Virtual CPU version 2.5+; cores=8; threads=8; visible RAM=47GiB; disk=3936GiB; free=1799GiB; environment=Docker Compose 5.6.1; kernel=Linux 6.12.113+deb13-amd64

The performance metrics in this table were measured against an SLA of 1000 ms.

| ID | Endpoint | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | /network/status | 125 | 52 | 65 | 0 | 0.00% | 4037.84 |
| 2 | /account/balance | 100 | 696 | 869 | 0 | 0.00% | 247.04 |
| 3 | /account/coins | 125 | 712 | 981 | 0 | 0.00% | 302.00 |
| 4 | /block | 175 | 682 | 948 | 80 | 0.32% | 417.11 |
| 5 | /block/transaction | 175 | 600 | 827 | 150 | 0.53% | 472.91 |
| 6 | /search/transactions (by hash) | 150 | 123 | 162 | 0 | 0.00% | 2255.63 |
| 7 | /search/transactions (by address) | 20 | 773 | 858 | 0 | 0.00% | 33.16 |
| 8 | /construction/metadata | 500 | 222 | 465 | 0 | 0.00% | 8548.24 |
