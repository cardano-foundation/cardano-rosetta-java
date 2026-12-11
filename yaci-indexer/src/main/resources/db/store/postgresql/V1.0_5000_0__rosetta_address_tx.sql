-- Rosetta-owned address -> transaction index, maintained by AddressTxIndex (rosetta.address-tx-index.enabled).
-- One row per (address, slot, tx) where the address (payment address or stake address) received an output
-- or had an output spent. Serves /search/transactions by address with one index range scan.
CREATE TABLE IF NOT EXISTS rosetta_address_tx
(
    address varchar(500) NOT NULL,
    slot    bigint       NOT NULL,
    tx_hash varchar(64)  NOT NULL,
    PRIMARY KEY (address, slot, tx_hash)
);

CREATE INDEX IF NOT EXISTS idx_rosetta_address_tx_slot ON rosetta_address_tx (slot);

-- One row (id = 1): the index is complete up to last_slot.
CREATE TABLE IF NOT EXISTS rosetta_address_tx_state
(
    id         smallint  NOT NULL PRIMARY KEY,
    last_slot  bigint    NOT NULL,
    updated_at timestamp NOT NULL
);
