package org.cardanofoundation.rosetta.yaciindexer.resource;

import java.math.BigInteger;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bloxbean.cardano.yaci.store.account.domain.StakeAccountRewardInfo;
import com.bloxbean.cardano.yaci.store.api.account.service.AccountService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountResourceTest {

  private static final String STAKE_ADDRESS = "stake_test1urpal63jnzqjkhn7ld5dfjzvesjs07u4pn2y88yk2a8250qgvnqhw";

  @Mock
  private AccountService accountService;
  @InjectMocks
  private AccountResource accountResource;

  @Test
  void returnsTheNodesRewardBalance() {
    when(accountService.getAccountInfo(STAKE_ADDRESS))
        .thenReturn(Optional.of(new StakeAccountRewardInfo(STAKE_ADDRESS, "pool1xyz", BigInteger.valueOf(42))));

    var info = accountResource.getStakeAccountDetails(STAKE_ADDRESS);

    assertThat(info.getStakeAddress()).isEqualTo(STAKE_ADDRESS);
    assertThat(info.getWithdrawableAmount()).isEqualTo(BigInteger.valueOf(42));
  }

  @Test
  void returnsZeroWhenNoRewardBalanceIsKnown() {
    when(accountService.getAccountInfo(STAKE_ADDRESS)).thenReturn(Optional.empty());

    var info = accountResource.getStakeAccountDetails(STAKE_ADDRESS);

    assertThat(info.getWithdrawableAmount()).isZero();
  }

  @Test
  void rejectsAnAddressThatIsNotAStakeAddress() {
    assertThatThrownBy(() -> accountResource.getStakeAccountDetails("addr_test1vru64wlzn85v7fecg0mz33lh00wlggqtquvzzuhf6vusyes32jz9w"))
        .isInstanceOf(IllegalArgumentException.class);
    verifyNoInteractions(accountService);
  }

}
