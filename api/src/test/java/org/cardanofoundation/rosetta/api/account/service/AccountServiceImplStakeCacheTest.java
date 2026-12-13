package org.cardanofoundation.rosetta.api.account.service;

import java.math.BigInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import org.cardanofoundation.rosetta.api.account.mapper.AccountMapper;
import org.cardanofoundation.rosetta.api.account.mapper.AddressBalanceMapper;
import org.cardanofoundation.rosetta.api.block.service.LedgerBlockService;
import org.cardanofoundation.rosetta.api.common.service.TokenRegistryService;
import org.cardanofoundation.rosetta.client.YaciHttpGateway;
import org.cardanofoundation.rosetta.client.model.domain.StakeAccountInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountServiceImplStakeCacheTest {

  private static final String STAKE = "stake1uyehkck0lajq8gr28t9uxnuvgcqrc6070x3k9r8048z8y5gh6ffgw";

  @Mock private LedgerAccountService ledgerAccountService;
  @Mock private LedgerBlockService ledgerBlockService;
  @Mock private AccountMapper accountMapper;
  @Mock private YaciHttpGateway yaciHttpGateway;
  @Mock private AddressBalanceMapper balanceMapper;
  @Mock private TokenRegistryService tokenRegistryService;
  @InjectMocks private AccountServiceImpl accountService;

  @BeforeEach
  void enableCache() {
    ReflectionTestUtils.setField(accountService, "stakeBalanceCacheSize", 100L);
    accountService.initStakeBalanceCache();
  }

  @Test
  void sameBlockIsServedFromTheCache() {
    StakeAccountInfo info = new StakeAccountInfo(STAKE, BigInteger.TEN, BigInteger.TEN);
    when(yaciHttpGateway.getStakeAccountRewards(STAKE)).thenReturn(info);

    StakeAccountInfo first = ReflectionTestUtils.invokeMethod(accountService, "getStakeAccountRewards", STAKE, 100L);
    StakeAccountInfo second = ReflectionTestUtils.invokeMethod(accountService, "getStakeAccountRewards", STAKE, 100L);

    verify(yaciHttpGateway, times(1)).getStakeAccountRewards(STAKE);
    assertThat(second).isSameAs(first);
  }

  @Test
  void aNewBlockQueriesTheNodeAgain() {
    when(yaciHttpGateway.getStakeAccountRewards(STAKE))
        .thenReturn(new StakeAccountInfo(STAKE, BigInteger.TEN, BigInteger.TEN));

    ReflectionTestUtils.invokeMethod(accountService, "getStakeAccountRewards", STAKE, 100L);
    ReflectionTestUtils.invokeMethod(accountService, "getStakeAccountRewards", STAKE, 101L);

    verify(yaciHttpGateway, times(2)).getStakeAccountRewards(STAKE);
  }

}
