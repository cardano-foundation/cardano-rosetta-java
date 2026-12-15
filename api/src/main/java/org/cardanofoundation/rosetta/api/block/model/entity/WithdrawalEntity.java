package org.cardanofoundation.rosetta.api.block.model.entity;

import java.math.BigInteger;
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
@Table(name = "withdrawal")
@IdClass(WithdrawalId.class)
public class WithdrawalEntity {

  @Id
  @Column(name = "address")
  private String address;

  @Id
  @Column(name = "tx_hash")
  private String txHash;

  @Column(name = "amount")
  private BigInteger amount;

}
