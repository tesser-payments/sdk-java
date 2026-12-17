package xyz.tesser.sdk.java.internal.signing;

import java.math.BigInteger;
import java.util.List;
import xyz.tesser.sdk.java.error.TesserError.SigningError;
import xyz.tesser.sdk.java.internal.util.Hex;

record SponsoredTransaction(BigInteger chainId, String to, String data, BigInteger value) {
    static SponsoredTransaction decode(String unsignedTransaction, NetworkType network) {
        SponsoredTransaction transaction =
                switch (network.format()) {
                    case EIP1559 -> decodeEip1559(unsignedTransaction);
                    case TEMPO -> decodeTempo(unsignedTransaction);
                };
        if (!transaction.chainId().equals(BigInteger.valueOf(network.chainId()))) {
            throw new SigningError("Unsigned transaction chain ID does not match the step network");
        }
        return transaction;
    }

    private static SponsoredTransaction decodeEip1559(String unsignedTransaction) {
        List<RlpItem> fields = RlpItem.transactionFields(unsignedTransaction, "0x02", 9);
        assertValidAccessList(fields.get(8));
        return decodeCall(fields.get(0), fields.subList(5, 8));
    }

    private static SponsoredTransaction decodeTempo(String unsignedTransaction) {
        List<RlpItem> fields = RlpItem.transactionFields(unsignedTransaction, "0x76", 13);
        assertValidAccessList(fields.get(5));
        assertSupportedTempoFields(fields);
        RlpItem call = fields.get(4).entries(1).get(0);
        return decodeCall(fields.get(0), call.entries(3));
    }

    private static void assertValidAccessList(RlpItem accessList) {
        accessList.forEachEntry(SponsoredTransaction::assertValidAccessListEntry);
    }

    private static void assertValidAccessListEntry(RlpItem entry) {
        List<RlpItem> fields = entry.entries(2);
        if (fields.get(0).bytes().length != 20) {
            throw new SigningError("Expected a 20-byte access list address");
        }
        fields.get(1)
                .forEachEntry(
                        key -> {
                            if (key.bytes().length != 32) {
                                throw new SigningError(
                                        "Expected a 32-byte access list storage key");
                            }
                        });
    }

    private static void assertSupportedTempoFields(List<RlpItem> fields) {
        byte[] validBefore = fields.get(8).bytes();
        byte[] validAfter = fields.get(9).bytes();
        if (validBefore.length != 0 || validAfter.length != 0) {
            throw new SigningError("Sponsored sends cannot preserve a Tempo validity window");
        }
        byte[] feePayer = fields.get(11).bytes();
        if (feePayer.length != 0 && !(feePayer.length == 1 && feePayer[0] == 0)) {
            throw new SigningError("Expected an unsigned Tempo fee payer");
        }
        fields.get(12).entries(0);
    }

    private static SponsoredTransaction decodeCall(RlpItem chainId, List<RlpItem> call) {
        byte[] destination = call.get(0).bytes();
        if (destination.length != 20) {
            throw new SigningError("Sponsored transactions require a 20-byte destination address");
        }
        BigInteger value = call.get(1).integer();
        byte[] data = call.get(2).bytes();
        return new SponsoredTransaction(
                chainId.integer(), "0x" + Hex.encode(destination), "0x" + Hex.encode(data), value);
    }
}
