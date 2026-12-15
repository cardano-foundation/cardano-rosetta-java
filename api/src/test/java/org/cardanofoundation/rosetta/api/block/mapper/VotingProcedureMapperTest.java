package org.cardanofoundation.rosetta.api.block.mapper;

import com.bloxbean.cardano.client.transaction.spec.governance.Vote;
import com.bloxbean.cardano.client.transaction.spec.governance.VoterType;
import com.bloxbean.cardano.client.transaction.spec.governance.actions.GovActionId;
import org.cardanofoundation.rosetta.api.block.model.domain.GovernancePoolVote;
import org.cardanofoundation.rosetta.api.block.model.entity.VotingProcedureEntity;
import org.cardanofoundation.rosetta.api.common.mapper.TokenRegistryMapperImpl;
import org.cardanofoundation.rosetta.common.mapper.DataMapper;
import org.cardanofoundation.rosetta.common.services.ProtocolParamService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for VotingProcedure mapping logic in TransactionMapper.
 * Tests the mapVotingProcedureEntityToGovernancePoolVote method which converts
 * database entities to domain models for SPO voting.
 */
@ExtendWith(MockitoExtension.class)
class VotingProcedureMapperTest {

  @Mock
  private ProtocolParamService protocolParamService;
  private TransactionMapper transactionMapper;

  @BeforeEach
  void setUp() {
    // Create real instances with dependencies
    DataMapper dataMapper = new DataMapper(new TokenRegistryMapperImpl());
    TransactionMapperUtils transactionMapperUtils = new TransactionMapperUtils(
        protocolParamService,
        dataMapper
    );

    transactionMapper = new TransactionMapperImpl(transactionMapperUtils);
  }

  @Nested
  class BasicMappingTests {

    @Test
    void shouldMapCompleteVotingProcedureEntityWithAllFields() {
      // given
      VotingProcedureEntity entity = createCompleteVotingProcedureEntity();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result).isNotNull();
      assertThat(result.getPoolCredentialHex()).isEqualTo("abcd1234567890abcdef");
      assertThat(result.getVote()).isEqualTo(Vote.YES);
      assertThat(result.getGovActionId()).isNotNull();
      assertThat(result.getGovActionId().getTransactionId()).isEqualTo("gov_action_tx_hash_123");
      assertThat(result.getGovActionId().getGovActionIndex()).isEqualTo(5);
      assertThat(result.getVoter()).isNotNull();
      assertThat(result.getVoter().getType()).isEqualTo(VoterType.STAKING_POOL_KEY_HASH);
      assertThat(result.getVoteRationale()).isNotNull();
      assertThat(result.getVoteRationale().getAnchorUrl()).isEqualTo("https://pool.example.com/vote-rationale.json");
    }

    @Test
    void shouldMapMinimalVotingProcedureEntityWithoutOptionalFields() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result).isNotNull();
      assertThat(result.getPoolCredentialHex()).isEqualTo("abcdef1234567890abcdef1234567890abcdef1234567890abcdef12");
      assertThat(result.getVote()).isEqualTo(Vote.YES); // Vote is required
      assertThat(result.getGovActionId()).isNotNull();
      assertThat(result.getVoteRationale()).isNull(); // No anchor provided
    }

    @Test
    void shouldHandleNullEntity() {
      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(null);

      // then
      assertThat(result).isNull();
    }

    @Test
    void shouldMapVoterHashToPoolCredentialHex() {
      // given
      String expectedHash = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba98";
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .voterHash(expectedHash)
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getPoolCredentialHex()).isEqualTo(expectedHash);
    }
  }

  @Nested
  class VoteConversionTests {

    @Test
    void shouldConvertYesVote() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .vote(org.cardanofoundation.rosetta.api.block.model.entity.Vote.YES)
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getVote()).isEqualTo(Vote.YES);
    }

    @Test
    void shouldConvertNoVote() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .vote(org.cardanofoundation.rosetta.api.block.model.entity.Vote.NO)
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getVote()).isEqualTo(Vote.NO);
    }

    @Test
    void shouldConvertAbstainVote() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .vote(org.cardanofoundation.rosetta.api.block.model.entity.Vote.ABSTAIN)
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getVote()).isEqualTo(Vote.ABSTAIN);
    }
  }

  @Nested
  class GovActionIdMappingTests {

    @Test
    void shouldMapGovActionTxHashAndIndex() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .govActionTxHash("action_tx_hash_999")
          .govActionIndex(42)
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getGovActionId()).isNotNull();
      assertThat(result.getGovActionId().getTransactionId()).isEqualTo("action_tx_hash_999");
      assertThat(result.getGovActionId().getGovActionIndex()).isEqualTo(42);
    }

    @Test
    void shouldHandleZeroGovActionIndex() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .govActionIndex(0)
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getGovActionId().getGovActionIndex()).isEqualTo(0);
    }

    @Test
    void shouldHandleLargeGovActionIndex() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .govActionIndex(Integer.MAX_VALUE)
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getGovActionId().getGovActionIndex()).isEqualTo(Integer.MAX_VALUE);
    }
  }

  @Nested
  class VoteRationaleMappingTests {

    @Test
    void shouldMapAnchorWhenBothUrlAndHashPresent() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .anchorUrl("https://example.com/rationale.json")
          .anchorHash("1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef")
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getVoteRationale()).isNotNull();
      assertThat(result.getVoteRationale().getAnchorUrl()).isEqualTo("https://example.com/rationale.json");
      assertThat(result.getVoteRationale().getAnchorDataHash()).hasSize(32); // Decoded from hex
    }

    @Test
    void shouldNotMapAnchorWhenOnlyUrlPresent() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .anchorUrl("https://example.com/rationale.json")
          .anchorHash(null)
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getVoteRationale()).isNull();
    }

    @Test
    void shouldNotMapAnchorWhenOnlyHashPresent() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .anchorUrl(null)
          .anchorHash("1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef")
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getVoteRationale()).isNull();
    }

    @Test
    void shouldNotMapAnchorWhenBothNull() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .anchorUrl(null)
          .anchorHash(null)
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getVoteRationale()).isNull();
    }
  }

  @Nested
  class VoterMappingTests {

    @Test
    void shouldCreateVoterWithStakingPoolKeyHashType() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getVoter()).isNotNull();
      assertThat(result.getVoter().getType()).isEqualTo(VoterType.STAKING_POOL_KEY_HASH);
    }

    @Test
    void shouldCreateCredentialFromVoterHash() {
      // given
      String voterHash = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba98";

      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .voterHash(voterHash)
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getVoter()).isNotNull();
      assertThat(result.getVoter().getCredential()).isNotNull();
      // Credential hash should be derived from voter hash
      assertThat(result.getVoter().getCredential().getBytes()).hasSize(28); // 224 bits = 28 bytes
    }
  }

  @Nested
  class EdgeCaseTests {

    @Test
    void shouldHandleEmptyStrings() {
      // given
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .anchorUrl("")
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result).isNotNull();
      assertThat(result.getVote()).isNotNull(); // Vote is required
      assertThat(result.getVoteRationale()).isNull(); // Empty URL is treated as null
    }

    @Test
    void shouldHandleSpecialCharactersInUrls() {
      // given
      String complexUrl = "https://example.com/path?param=value&other=test#anchor";
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .anchorUrl(complexUrl)
          .anchorHash("1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef")
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result.getVoteRationale()).isNotNull();
      assertThat(result.getVoteRationale().getAnchorUrl()).isEqualTo(complexUrl);
    }

    @Test
    void shouldHandleVeryLongTxHashes() {
      // given
      String longHash = "a".repeat(64); // Standard Cardano tx hash length
      VotingProcedureEntity entity = createMinimalVotingProcedureEntity().toBuilder()
          .txHash(longHash)
          .govActionTxHash(longHash)
          .build();

      // when
      GovernancePoolVote result = transactionMapper.mapVotingProcedureEntityToGovernancePoolVote(entity);

      // then
      assertThat(result).isNotNull();
      assertThat(result.getGovActionId().getTransactionId()).isEqualTo(longHash);
    }
  }

  // Helper methods

  private VotingProcedureEntity createCompleteVotingProcedureEntity() {
    VotingProcedureEntity entity = VotingProcedureEntity.builder()
        .id(UUID.randomUUID())
        .txHash("tx_hash_123")
        .voterHash("abcd1234567890abcdef")
        .voterType(org.cardanofoundation.rosetta.api.block.model.entity.VoterType.STAKING_POOL_KEY_HASH)
        .govActionTxHash("gov_action_tx_hash_123")
        .govActionIndex(5)
        .idx(0)
        .txIndex(10)
        .vote(org.cardanofoundation.rosetta.api.block.model.entity.Vote.YES)
        .anchorUrl("https://pool.example.com/vote-rationale.json")
        .anchorHash("fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210")
        .epoch(450)
        .slot(123456789L)
        .blockNumber(9876543L)
        .blockTime(1704067200L)
        .updateDateTime(LocalDateTime.now())
        .build();
    return entity;
  }

  private VotingProcedureEntity createMinimalVotingProcedureEntity() {
    VotingProcedureEntity entity = VotingProcedureEntity.builder()
        .id(UUID.randomUUID())
        .txHash("minimal_tx_hash")
        .voterHash("abcdef1234567890abcdef1234567890abcdef1234567890abcdef12") // Valid 56-char hex
        .voterType(org.cardanofoundation.rosetta.api.block.model.entity.VoterType.STAKING_POOL_KEY_HASH)
        .govActionTxHash("minimal_gov_action")
        .govActionIndex(1)
        .idx(0)
        .txIndex(5)
        .vote(org.cardanofoundation.rosetta.api.block.model.entity.Vote.YES) // Vote is required
        .epoch(1)
        .slot(1L)
        .blockNumber(1L)
        .blockTime(1L)
        .updateDateTime(LocalDateTime.now())
        .build();
    // Optional fields (anchorUrl, anchorHash) left as null
    return entity;
  }

}
