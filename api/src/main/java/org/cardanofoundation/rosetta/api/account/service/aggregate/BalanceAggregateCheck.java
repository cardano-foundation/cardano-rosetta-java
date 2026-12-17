package org.cardanofoundation.rosetta.api.account.service.aggregate;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import org.cardanofoundation.rosetta.api.account.model.repository.AddressBalanceCurrentRepository;
import org.cardanofoundation.rosetta.api.account.model.repository.AddressBalanceCurrentRepository.CurrentRow;
import org.cardanofoundation.rosetta.api.account.service.LedgerAccountService;

/**
 * One comparison of yaci-store's {@code address_balance_current} with the unspent outputs, for a sample of addresses,
 * at the last block the account module has processed. Everything is read in one REPEATABLE READ snapshot. The sample
 * is bounded (summing the unspent outputs of every address is the cost the table exists to avoid): addresses that
 * received outputs in the hour before that block, plus a run of addresses from a random point of the table's key.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "cardano.rosetta.BALANCE_AGGREGATE_ENABLED", havingValue = "true")
public class BalanceAggregateCheck {

  /** How far back (in slots) "recently changed" addresses are taken from: one hour. */
  static final long RECENT_SLOTS = 3_600;

  private static final List<String> RANDOM_KEY_PREFIXES = List.of("addr1", "addr_test1", "Ae2t", "DdzF");
  private static final String RANDOM_KEY_CHARS = "023456789acdefghjklmnpqrstuvwxyz";

  private final AddressBalanceCurrentRepository repository;
  private final LedgerAccountService ledgerAccountService;
  private final RandomGenerator random = new SecureRandom();

  /** One address whose current balance differs from its unspent outputs. */
  public record Mismatch(String address, long block, Map<String, BigInteger> aggregate, Map<String, BigInteger> utxos) {
  }

  /**
   * @param block      the module's last processed block, or null when it has processed none yet
   * @param compared   addresses compared
   * @param mismatches addresses whose balances differ
   */
  public record Result(@Nullable Long block, int compared, List<Mismatch> mismatches) {
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Result check(int recentAddresses, int randomAddresses) {
    Optional<Long> lastProcessed = repository.findLastProcessedBlock();
    if (lastProcessed.isEmpty()) {
      return new Result(null, 0, List.of());
    }
    long block = lastProcessed.get();

    Set<String> sample = new LinkedHashSet<>();
    repository.findSlotOfBlock(block).ifPresent(slot ->
        sample.addAll(repository.findAddressesReceivingOutputs(Math.max(0, slot - RECENT_SLOTS), slot, recentAddresses)));
    List<String> fromRandomKey = repository.findAddressesFrom(randomKey(), randomAddresses);
    sample.addAll(fromRandomKey.isEmpty() ? repository.findAddressesFrom("", randomAddresses) : fromRandomKey);
    if (sample.isEmpty()) {
      return new Result(block, 0, List.of());
    }

    Map<String, List<CurrentRow>> rowsByAddress = repository.findCurrentRows(sample).stream()
        .collect(Collectors.groupingBy(CurrentRow::address));
    int compared = 0;
    List<Mismatch> mismatches = new ArrayList<>();
    for (String address : sample) {
      List<CurrentRow> rows = rowsByAddress.getOrDefault(address, List.of());
      if (changedAfter(rows, block)) {
        continue; // its rows are already past the snapshot's block (written before that block was committed)
      }
      compared++;
      compare(address, block, rows, ledgerAccountService.sumUnspentOutputs(address, block)).ifPresent(mismatches::add);
    }

    return new Result(block, compared, mismatches);
  }

  static boolean changedAfter(List<CurrentRow> rows, long block) {
    return rows.stream().anyMatch(r -> r.block() != null && r.block() > block);
  }

  /** Compares non-zero quantities per unit; a negative or missing quantity in the table is a mismatch too. */
  static Optional<Mismatch> compare(String address, long block, List<CurrentRow> rows, List<AddressBalance> utxos) {
    Map<String, BigInteger> aggregate = new HashMap<>();
    for (CurrentRow row : rows) {
      BigInteger quantity = row.quantity() == null ? BigInteger.valueOf(-1) : row.quantity();
      if (quantity.signum() != 0) {
        aggregate.put(row.unit(), quantity);
      }
    }
    Map<String, BigInteger> fromUtxos = new HashMap<>();
    for (AddressBalance balance : utxos) {
      if (balance.quantity().signum() != 0) {
        fromUtxos.put(balance.unit(), balance.quantity());
      }
    }

    return aggregate.equals(fromUtxos) ? Optional.empty() : Optional.of(new Mismatch(address, block, aggregate, fromUtxos));
  }

  private String randomKey() {
    StringBuilder key = new StringBuilder(RANDOM_KEY_PREFIXES.get(random.nextInt(RANDOM_KEY_PREFIXES.size())));
    for (int i = 0; i < 3; i++) {
      key.append(RANDOM_KEY_CHARS.charAt(random.nextInt(RANDOM_KEY_CHARS.length())));
    }
    return key.toString();
  }

}
