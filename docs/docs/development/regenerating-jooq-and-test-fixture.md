---
sidebar_position: 5
title: Regenerating jOOQ Classes and the Test Fixture
description: When and how to regenerate the generated jOOQ classes and the devkit H2 test fixture
---

# Regenerating jOOQ Classes and the Test Fixture

The `api` module depends on two generated artifacts that describe the indexer database written by
[Yaci Store](https://github.com/bloxbean/yaci-store). Both have to follow the schema when it changes.

| Artifact | Location | Used by |
|---|---|---|
| jOOQ classes | `api/src/main/java/org/cardanofoundation/rosetta/api/jooq/` | jOOQ queries (transaction search, address history, token metadata) |
| devkit test fixture | `testData/devkit.db.mv.db`, `testData/testdata.json` | integration tests on H2 |

## When to regenerate

Regenerate both with every upgrade of Yaci Store (`yaci-store.version` in the root `pom.xml`) that changes the
schema, and whenever a Rosetta indexer migration (`yaci-indexer/src/main/resources/db/store/`) or the way the
indexer writes data changes. The tables are owned by Yaci Store, so the generated classes and the fixture do not
fail on their own when they fall behind: they keep compiling and passing against a schema that is no longer
the one that ships.

## jOOQ classes

Classes are generated only for the tables Rosetta queries with jOOQ, listed in the `jooq.db.includes` property
of `api/pom.xml`. To query another table with jOOQ, add it to that list and regenerate.

1. Start an indexer of the current version against an empty PostgreSQL database (for example with Docker
   Compose). The indexer creates the schema with its migrations at startup; no synced data is needed.
2. Generate the classes against that database:

   ```bash
   mvn -pl api -Pjooq-codegen-postgres generate-sources \
     -Djooq.db.url='jdbc:postgresql://localhost:5432/rosetta-java?currentSchema=public' \
     -Djooq.db.schema=public
   ```

3. Review the diff of the generated classes: it shows which columns of the queried tables changed.
4. Run `mvn test -pl api`.

## devkit test fixture

The fixture is produced by running the Rosetta indexer against a fresh
[yaci-cli](https://github.com/bloxbean/yaci-devkit) devnet and submitting the transactions of the
`test-data-generator` module. The steps are scripted in
`.claude/skills/cardano-rosetta-java-regenerate-testdata-db/` (see its `SKILL.md`):

```bash
.claude/skills/cardano-rosetta-java-regenerate-testdata-db/regen-devkit-db.sh
```

It needs yaci-cli on the `PATH`, Java 25 and Maven. yaci-cli runs an x86_64 `cardano-node`: on Apple Silicon
this needs Rosetta 2, on Linux x86_64 it runs natively.

Some test assertions depend on absolute values in the fixture (transaction counts, sizes, the chain tip slot).
After a regeneration, update them to the new fixture; `SKILL.md` lists the usual cases.
