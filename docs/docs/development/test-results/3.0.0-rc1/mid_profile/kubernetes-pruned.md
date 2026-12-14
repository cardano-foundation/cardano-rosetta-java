Data is taken from the test with spent UTXOs retained for 30 days by setting `REMOVE_SPENT_UTXOS=true` and `REMOVE_SPENT_UTXOS_LAST_BLOCKS_GRACE_COUNT=129600`. After the first pruning pass the `tx_input` and `address_utxo` tables were compacted with `VACUUM FULL` (database 844 GB to 248 GB).

The API and indexer images for this run are built from the `devel` branch at commit `13ae0ce4c` (not the 3.0.0-rc1 release images), so a comparison with the unpruned tables also includes those code changes.

The performance metrics in this table were measured against an SLA of 1000 ms. Balance, coins, `/network/status` and `/construction/metadata` reached the highest concurrency level of the test (500), so their real maximum is higher.

| ID | Endpoint                              | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec   |
|----|---------------------------------------|------------------|----------|----------|---------|----------------|------------|
| 1  | /network/status                       | 500              | 325      | 386      | 0       | 0.00%          | 2417.03    |
| 2  | /account/balance                      | 500              | 470      | 596      | 0       | 0.00%          | 1905.69    |
| 3  | /account/coins                        | 500              | 546      | 762      | 0       | 0.00%          | 1830.86    |
| 4  | /block                                | 125              | 212      | 252      | 0       | 0.00%          | 929.07     |
| 5  | /block/transaction                    | 125              | 122      | 148      | 0       | 0.00%          | 1667.12    |
| 6  | /search/transactions (by hash)        | 125              | 124      | 148      | 0       | 0.00%          | 1611.62    |
| 7  | /search/transactions (by address)     | 125              | 210      | 248      | 0       | 0.00%          | 921.16     |
| 8  | /construction/metadata                | 500              | 202      | 300      | 0       | 0.00%          | 4758.62    |
