package org.cardanofoundation.rosetta.api.account.mapper;

import java.math.BigInteger;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;

import static org.cardanofoundation.rosetta.common.util.Constants.LOVELACE;

@Service
@Slf4j
public class AddressBalanceMapperImpl implements AddressBalanceMapper {

    @Override
    public AddressBalance convertToAdaAddressBalance(String stakeAddress, BigInteger withdrawableReward, Long number) {
        return AddressBalance.builder()
                .address(stakeAddress)
                .unit(LOVELACE)
                .quantity(withdrawableReward)
                .number(number)
                .build();
    }

}
