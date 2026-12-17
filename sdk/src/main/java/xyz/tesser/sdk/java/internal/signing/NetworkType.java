package xyz.tesser.sdk.java.internal.signing;

import java.util.Map;
import java.util.TreeSet;
import xyz.tesser.sdk.java.error.TesserError;

record NetworkType(long chainId, Format format) {
    static final String SOLANA = "SOLANA";

    enum Format {
        EIP1559,
        TEMPO
    }

    private static final Map<String, NetworkType> SPONSORED_NETWORKS =
            Map.of(
                    "BASE", new NetworkType(8453, Format.EIP1559),
                    "BASE_SEPOLIA", new NetworkType(84532, Format.EIP1559),
                    "ETHEREUM", new NetworkType(1, Format.EIP1559),
                    "ETHEREUM_SEPOLIA", new NetworkType(11155111, Format.EIP1559),
                    "POLYGON", new NetworkType(137, Format.EIP1559),
                    "POLYGON_AMOY", new NetworkType(80002, Format.EIP1559),
                    "TEMPO", new NetworkType(4217, Format.TEMPO),
                    "TEMPO_MODERATO", new NetworkType(42431, Format.TEMPO));

    static NetworkType resolveSponsoredNetwork(String network) {
        NetworkType type = SPONSORED_NETWORKS.get(network);
        if (type != null) {
            return type;
        }
        var supported = new TreeSet<>(SPONSORED_NETWORKS.keySet());
        supported.add(SOLANA);
        throw new TesserError.ConfigError(
                "Unsupported network for step signing: '"
                        + network
                        + "'. Supported networks: "
                        + String.join(", ", supported)
                        + ".");
    }
}
