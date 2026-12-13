Data is taken from the test with spent UTXOs retained for 30 days by setting `REMOVE_SPENT_UTXOS=true` and `REMOVE_SPENT_UTXOS_LAST_BLOCKS_GRACE_COUNT=129600`. After the first pruning pass the `tx_input` and `address_utxo` tables were compacted with `VACUUM FULL` (database 844 GB to 248 GB).

The API image for this run is built from the `devel` branch at commit `f991603dd` (not the 3.0.0-rc1 release image), so the comparison with the unpruned table also includes that API change.

The performance metrics in this table were measured against an SLA of 1000 ms. Balance, coins and `/construction/metadata` reached the highest concurrency level of the test (500), so their real maximum is higher.

| ID | Endpoint                              | Max Concurrency | p95 (ms) | p99 (ms) | Non-2xx | Error Rate (%) | Reqs/sec   |
|----|---------------------------------------|------------------|----------|----------|---------|----------------|------------|
| 1  | /network/status                       | 125              | 96       | 108      | 0       | 0.00%          | 2072.19    |
| 2  | /account/balance                      | 500              | 558      | 663      | 0       | 0.00%          | 1457.75    |
| 3  | /account/coins                        | 500              | 687      | 774      | 0       | 0.00%          | 1415.48    |
| 4  | /block                                | 125              | 370      | 446      | 0       | 0.00%          | 546.49     |
| 5  | /block/transaction                    | 125              | 144      | 179      | 0       | 0.00%          | 1456.22    |
| 6  | /search/transactions (by hash)        | 125              | 140      | 168      | 0       | 0.00%          | 1423.98    |
| 7  | /search/transactions (by address)     | 125              | 250      | 292      | 0       | 0.00%          | 750.73     |
| 8  | /construction/metadata                | 500              | 233      | 293      | 0       | 0.00%          | 4218.39    |
