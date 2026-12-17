package xyz.tesser.sdk.java.internal.signing;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import xyz.tesser.sdk.java.error.TesserError;

class NetworkTypeTest {

    @Test
    void unknownNetworkThrowsConfigErrorListingSupportedNetworksSorted() {
        assertThatThrownBy(() -> NetworkType.resolveSponsoredNetwork("MARS_TESTNET"))
                .isInstanceOf(TesserError.ConfigError.class)
                .hasMessageContaining("MARS_TESTNET")
                .hasMessageContaining(
                        "BASE, BASE_SEPOLIA, ETHEREUM, ETHEREUM_SEPOLIA, POLYGON, POLYGON_AMOY,"
                                + " SOLANA, TEMPO, TEMPO_MODERATO");
    }

    @Test
    void lookupIsCaseSensitiveMatchingTheKotlinSdk() {
        assertThatThrownBy(() -> NetworkType.resolveSponsoredNetwork("base_sepolia"))
                .isInstanceOf(TesserError.ConfigError.class);
    }
}
