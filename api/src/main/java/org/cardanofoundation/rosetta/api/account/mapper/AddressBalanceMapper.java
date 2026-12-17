package org.cardanofoundation.rosetta.api.account.mapper;

import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import java.math.BigInteger;

public interface AddressBalanceMapper {

    AddressBalance convertToAdaAddressBalance(String stakeAddress, BigInteger withdrawableReward, Long number);

}
