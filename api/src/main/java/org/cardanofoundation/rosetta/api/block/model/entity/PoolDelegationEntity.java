package org.cardanofoundation.rosetta.api.block.model.entity;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Immutable
@Table(name = "delegation")
@IdClass(PoolDelegationId.class)
public class PoolDelegationEntity {

  @Id
  @Column(name = "tx_hash")
  private String txHash;

  @Id
  @Column(name = "cert_index")
  private long certIndex;

  @Column(name = "pool_id")
  private String poolId;

  @Column(name = "address")
  private String address;

}
