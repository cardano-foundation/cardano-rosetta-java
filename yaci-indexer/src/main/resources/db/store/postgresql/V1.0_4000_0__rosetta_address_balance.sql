-- Rosetta-owned current balance per (address, unit), maintained by AddressBalanceAggregate
-- (rosetta.balance-aggregate.enabled). It answers /account/balance in O(#units) instead of summing
-- every unspent output of the address.

-- Balance at the state's last_block.
CREATE TABLE IF NOT EXISTS rosetta_address_balance
(
    address  varchar(500) NOT NULL,
    unit     varchar(255) NOT NULL,
    quantity numeric(38)  NOT NULL,
    PRIMARY KEY (address, unit)
);

-- Net change per (address, unit, slot) after the snapshot, kept for the pruning grace window:
-- the balance at block N is the current balance minus the deltas of the blocks after N.
CREATE TABLE IF NOT EXISTS rosetta_address_balance_delta
(
    address varchar(500) NOT NULL,
    unit    varchar(255) NOT NULL,
    slot    bigint       NOT NULL,
    block   bigint       NOT NULL,
    delta   numeric(38)  NOT NULL,
    PRIMARY KEY (address, unit, slot)
);

CREATE INDEX IF NOT EXISTS idx_rosetta_address_balance_delta_slot ON rosetta_address_balance_delta (slot);

-- One row (id = 1): last_slot/last_block = the balances are exact at this block;
-- journal_from_block = the oldest block a historical balance can be derived for.
CREATE TABLE IF NOT EXISTS rosetta_address_balance_state
(
    id                 smallint  NOT NULL PRIMARY KEY,
    last_slot          bigint    NOT NULL,
    last_block         bigint    NOT NULL,
    journal_from_slot  bigint    NOT NULL,
    journal_from_block bigint    NOT NULL,
    updated_at         timestamp NOT NULL
);
