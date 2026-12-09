package org.cardanofoundation.rosetta.api.common.model;

/**
 * Which token metadata columns are read from {@code cip26_metadata} and {@code cip68_metadata}.
 * Each level includes the previous one. Only what can reach the wire is read: the logo columns
 * hold base64 images of up to ~87 KB, so they are not even selected when they will not be served.
 */
public enum TokenMetadataFields {

    /** Only {@code decimals}: {@code TOKEN_REGISTRY_ENABLED=false}, the wire carries only policyId and decimals. */
    DECIMALS,

    /** Also name, description, ticker, url and version: {@code TOKEN_REGISTRY_ENABLED=true}. */
    DETAILS,

    /** Also logo (and the CIP-68 image): {@code TOKEN_REGISTRY_ENABLED=true} and {@code TOKEN_REGISTRY_LOGO_FETCH=true}. */
    DETAILS_AND_LOGO;

    public static TokenMetadataFields of(boolean tokenRegistryEnabled, boolean logoEnabled) {
        if (!tokenRegistryEnabled) {
            return DECIMALS;
        }

        return logoEnabled ? DETAILS_AND_LOGO : DETAILS;
    }

    public boolean includesDetails() {
        return this != DECIMALS;
    }

    public boolean includesLogo() {
        return this == DETAILS_AND_LOGO;
    }

}
