Release image `3.0.0-rc1-pre-release`, unpruned (`REMOVE_SPENT_UTXOS=false`), Docker Compose on 8 vCPU / 47 GB RAM.

The performance metrics in this table were measured against an SLA of 1000 ms.

| ID | Endpoint                              | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec   |
|----|---------------------------------------|------------------|----------|----------|---------|----------------|------------|
| 1  | /network/status                       | 125              | 50       | 64       | 0       | 0.00%          | 4217.51    |
| 2  | /account/balance                      | 88               | 816      | 928      | 0       | 0.00%          | 179.68     |
| 3  | /account/coins                        | 96               | 829      | 957      | 0       | 0.00%          | 192.20     |
| 4  | /block                                | 150              | 696      | 862      | 0       | 0.00%          | 365.47     |
| 5  | /block/transaction                    | 150              | 129      | 163      | 0       | 0.00%          | 2151.80    |
| 6  | /search/transactions (by hash)        | 150              | 138      | 183      | 0       | 0.00%          | 1967.68    |
| 7  | /search/transactions (by address) | 16               | 736      | 814      | 0       | 0.00%          | 27.23      |
| 8  | /construction/metadata                | 500              | 128      | 246      | 0       | 0.00%          | 10172.58   |
