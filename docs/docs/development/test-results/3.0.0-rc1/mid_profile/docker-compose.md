API and indexer images built from the `devel` branch at commit `13ae0ce4c` (not the 3.0.0-rc1 release images), unpruned (`REMOVE_SPENT_UTXOS=false`), Docker Compose on 8 vCPU / 47 GB RAM.

The performance metrics in this table were measured against an SLA of 1000 ms and an error threshold of 1%. `/network/status` and `/construction/metadata` reached the highest concurrency level of the test (500), so their real maximum is higher. `/block` and `/search/transactions` (by hash) had a small share of non-2xx responses at the highest concurrency levels (0.35% and 0.28%), within the 1% threshold.

| ID | Endpoint                              | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec   |
|----|---------------------------------------|------------------|----------|----------|---------|----------------|------------|
| 1  | /network/status                       | 500              | 168      | 210      | 0       | 0.00%          | 5067.75    |
| 2  | /account/balance                      | 100              | 609      | 792      | 0       | 0.00%          | 282.27     |
| 3  | /account/coins                        | 100              | 593      | 751      | 0       | 0.00%          | 282.86     |
| 4  | /block                                | 175              | 389      | 517      | 150     | 0.35%          | 716.99     |
| 5  | /block/transaction                    | 150              | 108      | 146      | 0       | 0.00%          | 2702.08    |
| 6  | /search/transactions (by hash)        | 175              | 141      | 203      | 138     | 0.28%          | 1614.61    |
| 7  | /search/transactions (by address)     | 28               | 828      | 951      | 0       | 0.00%          | 47.56      |
| 8  | /construction/metadata                | 500              | 155      | 343      | 0       | 0.00%          | 9338.38    |
