Release images `3.0.0-rc1-pre-release`, unpruned (`REMOVE_SPENT_UTXOS=false`), Kubernetes (k3s) on 16 vCPU / 94 GB RAM, API reached through its pod IP.

The performance metrics in this table were measured against an SLA of 1000 ms.

| ID | Endpoint                              | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec   |
|----|---------------------------------------|------------------|----------|----------|---------|----------------|------------|
| 1  | /network/status                       | 125              | 92       | 104      | 0       | 0.00%          | 2349.41    |
| 2  | /account/balance                      | 125              | 726      | 891      | 0       | 0.00%          | 267.44     |
| 3  | /account/coins                        | 150              | 803      | 992      | 0       | 0.00%          | 298.20     |
| 4  | /block                                | 125              | 816      | 957      | 0       | 0.00%          | 230.12     |
| 5  | /block/transaction                    | 125              | 168      | 208      | 0       | 0.00%          | 1296.68    |
| 6  | /search/transactions (by hash)        | 125              | 162      | 195      | 0       | 0.00%          | 1268.69    |
| 7  | /search/transactions (by address) | 12               | 831      | 999      | 0       | 0.00%          | 19.25      |
| 8  | /construction/metadata                | 500              | 215      | 467      | 0       | 0.00%          | 4582.90    |
