- **Hardware Profile:** mid_profile
- **Machine Specs:** 16 vCPUs, 94GB RAM; CPU=QEMU Virtual CPU version 2.5+; cores=16; threads=16; visible RAM=94GiB; disk=3935GiB; free=1421GiB; environment=k3s version v1.34.5+k3s1 (c2661bc1); kernel=Linux 6.12.107+deb13-amd64

The performance metrics in this table were measured against an SLA of 1000 ms.

| ID | Endpoint | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | /network/status | 4 | 13 | 17 | 0 | 0.00% | 378.12 |
| 2 | /account/balance | 100 | 535 | 692 | 0 | 0.00% | 287.41 |
| 3 | /account/coins | 125 | 663 | 969 | 0 | 0.00% | 310.81 |
| 4 | /block | 125 | 693 | 824 | 0 | 0.00% | 274.17 |
| 5 | /block/transaction | 125 | 595 | 777 | 0 | 0.00% | 341.34 |
| 6 | /search/transactions (by hash) | 4 | 13 | 18 | 0 | 0.00% | 349.56 |
| 7 | /search/transactions (by address) | 12 | 834 | 965 | 0 | 0.00% | 20.06 |
| 8 | /construction/metadata | 4 | 12 | 17 | 0 | 0.00% | 374.20 |
