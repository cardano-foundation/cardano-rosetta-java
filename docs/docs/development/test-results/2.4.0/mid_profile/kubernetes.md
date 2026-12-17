- **Hardware Profile:** mid_profile
- **Machine Specs:** 16 vCPUs, 94GB RAM; CPU=QEMU Virtual CPU version 2.5+; cores=16; threads=16; visible RAM=94GiB; disk=3935GiB; free=1616GiB; environment=k3s version v1.34.5+k3s1 (c2661bc1); kernel=Linux 6.12.113+deb13-amd64

The performance metrics in this table were measured against an SLA of 1000 ms.

| ID | Endpoint | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | /network/status | 4 | 13 | 18 | 0 | 0.00% | 373.40 |
| 2 | /account/balance | 125 | 664 | 974 | 0 | 0.00% | 288.36 |
| 3 | /account/coins | 125 | 640 | 953 | 0 | 0.00% | 309.23 |
| 4 | /block | 125 | 799 | 981 | 0 | 0.00% | 239.27 |
| 5 | /block/transaction | 125 | 627 | 852 | 0 | 0.00% | 334.08 |
| 6 | /search/transactions (by hash) | 4 | 13 | 18 | 0 | 0.00% | 367.14 |
| 7 | /search/transactions (by address) | 12 | 781 | 895 | 0 | 0.00% | 20.35 |
| 8 | /construction/metadata | 4 | 12 | 17 | 0 | 0.00% | 374.10 |
