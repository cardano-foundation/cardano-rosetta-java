-- Rosetta-owned unspent outputs per address for /account/coins, maintained by AddressBalanceAggregate together
-- with rosetta_address_balance (same watermark, bootstrap and rollback). Holds only unspent outputs, so a coins
-- request reads its address's rows without probing tx_input for every output.
CREATE TABLE IF NOT EXISTS rosetta_utxo_unspent
(
    owner_addr   varchar(500) NOT NULL,
    tx_hash      varchar(64)  NOT NULL,
    output_index smallint     NOT NULL,
    slot         bigint       NOT NULL,
    amounts      jsonb        NOT NULL,
    PRIMARY KEY (owner_addr, tx_hash, output_index)
);

-- Spends are applied by output reference.
CREATE UNIQUE INDEX IF NOT EXISTS idx_rosetta_utxo_unspent_ref ON rosetta_utxo_unspent (tx_hash, output_index);
CREATE INDEX IF NOT EXISTS idx_rosetta_utxo_unspent_slot ON rosetta_utxo_unspent (slot);

-- Outputs removed by a spend, kept for the rollback depth (k = 2160 blocks) so a rollback can put them back.
CREATE TABLE IF NOT EXISTS rosetta_utxo_spent_journal
(
    tx_hash      varchar(64) NOT NULL,
    output_index smallint    NOT NULL,
    spent_slot   bigint      NOT NULL,
    PRIMARY KEY (tx_hash, output_index)
);

CREATE INDEX IF NOT EXISTS idx_rosetta_utxo_spent_journal_slot ON rosetta_utxo_spent_journal (spent_slot);

-- The balances already bootstrapped by V1.0_4000_0 have no matching unspent set: start both again from one snapshot.
DELETE FROM rosetta_address_balance_state;
