package org.cardanofoundation.rosetta.yaciindexer.service;

import javax.annotation.Nullable;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.bloxbean.cardano.yaci.store.account.service.StakeAccountRewardProvider;
import com.bloxbean.cardano.yaci.store.api.account.service.AccountService;
import com.bloxbean.cardano.yaci.store.core.service.local.LocalClientProviderManager;
import com.bloxbean.cardano.yaci.store.core.storage.api.EraStorage;

/**
 * The current reward balance of a stake address comes from yaci-store's account module: a
 * {@code DelegationsAndRewardAccounts} local-state query to the node, in the current era. yaci-store defines this bean
 * only when its account module (or its REST API) is on; here it is always defined when a node-to-client connection is
 * configured, and yaci-store's own definition then backs off ({@code @ConditionalOnMissingBean}).
 */
@Configuration
public class StakeAccountRewardsConfiguration {

  @Bean
  @ConditionalOnExpression("'${store.cardano.n2c-node-socket-path:}' != '' || '${store.cardano.n2c-host:}' != ''")
  public AccountService stakeAccountRewardsService(@Nullable LocalClientProviderManager localClientProviderManager,
                                                   EraStorage eraStorage,
                                                   ObjectProvider<StakeAccountRewardProvider> rewardProvider) {
    // a StakeAccountRewardProvider (e.g. yaci-store's adapot module) is used when the node does not answer
    return new AccountService(localClientProviderManager, eraStorage, rewardProvider.getIfAvailable());
  }

}
