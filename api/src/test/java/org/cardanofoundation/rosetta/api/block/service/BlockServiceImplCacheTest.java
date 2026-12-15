package org.cardanofoundation.rosetta.api.block.service;

import java.math.BigInteger;
import java.util.Optional;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.cardanofoundation.rosetta.api.block.model.domain.Block;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockIdentifierExtended;
import org.cardanofoundation.rosetta.api.block.model.domain.ProtocolParams;
import org.cardanofoundation.rosetta.common.exception.ApiException;
import org.cardanofoundation.rosetta.common.services.ProtocolParamService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BlockServiceImplCacheTest {

  private static final long TIP = 10_000;

  @Mock
  private LedgerBlockService ledgerBlockService;
  @Mock
  private ProtocolParamService protocolParamService;
  @Mock
  private ProtocolParams protocolParams;
  @InjectMocks
  private BlockServiceImpl blockService;

  @BeforeEach
  void enableCache() {
    ReflectionTestUtils.setField(blockService, "blockCacheSize", 100L);
    blockService.initCache();
    when(protocolParamService.findProtocolParameters()).thenReturn(protocolParams);
    when(protocolParams.getPoolDeposit()).thenReturn(BigInteger.TEN);
    when(ledgerBlockService.findLatestBlockIdentifier())
        .thenReturn(BlockIdentifierExtended.builder().number(TIP).build());
  }

  @Nested
  class ImmutableBlock {

    private final long number = TIP - 2160;

    @Test
    void secondRequestByHashIsServedFromTheCache() {
      when(ledgerBlockService.findBlock(null, "h")).thenReturn(block(number, "h"));

      Block first = blockService.findBlock(null, "h");
      Block second = blockService.findBlock(null, "h");

      verify(ledgerBlockService, times(1)).findBlock(null, "h");
      assertThat(second).isEqualTo(first).isNotSameAs(first);
      assertThat(second.getPoolDeposit()).isEqualTo("10");
    }

    @Test
    void requestByNumberIsServedFromABlockCachedByHash() {
      when(ledgerBlockService.findBlock(null, "h")).thenReturn(block(number, "h"));

      blockService.findBlock(null, "h");
      Block byNumber = blockService.findBlock(number, null);

      verify(ledgerBlockService, times(0)).findBlock(number, null);
      assertThat(byNumber.getHash()).isEqualTo("h");
    }

    @Test
    void hashAndNumberThatDoNotMatchTheCachedBlockGoToTheDatabase() {
      when(ledgerBlockService.findBlock(null, "h")).thenReturn(block(number, "h"));
      when(ledgerBlockService.findBlock(number + 1, "h")).thenReturn(Optional.empty());

      blockService.findBlock(null, "h");

      assertThatThrownBy(() -> blockService.findBlock(number + 1, "h")).isInstanceOf(ApiException.class);
      verify(ledgerBlockService, times(1)).findBlock(number + 1, "h");
    }
  }

  @Nested
  class RecentBlock {

    @Test
    void blocksWithinKOfTheTipAreNeverCached() {
      long number = TIP - 2159;
      when(ledgerBlockService.findBlock(null, "r")).thenReturn(block(number, "r"));

      blockService.findBlock(null, "r");
      blockService.findBlock(null, "r");

      verify(ledgerBlockService, times(2)).findBlock(null, "r");
    }
  }

  private static Optional<Block> block(long number, String hash) {
    return Optional.of(Block.builder().number(number).hash(hash).build());
  }

}
