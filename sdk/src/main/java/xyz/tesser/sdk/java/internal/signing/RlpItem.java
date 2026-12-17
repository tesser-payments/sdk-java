package xyz.tesser.sdk.java.internal.signing;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import xyz.tesser.sdk.java.error.TesserError.SigningError;
import xyz.tesser.sdk.java.internal.util.Hex;

final class RlpItem {
    private final boolean isList;
    private final ByteBuffer payload;

    private RlpItem(boolean isList, ByteBuffer payload) {
        this.isList = isList;
        this.payload = payload;
    }

    static List<RlpItem> transactionFields(
            String unsignedTransaction, String prefix, int fieldCount) {
        if (!unsignedTransaction.startsWith(prefix)) {
            throw new SigningError("Expected a " + prefix + " unsigned transaction");
        }
        byte[] bytes;
        try {
            bytes = Hex.decode(unsignedTransaction.substring(prefix.length()));
        } catch (IllegalArgumentException e) {
            throw new SigningError("Expected a 0x-prefixed hex transaction", e);
        }
        ByteBuffer input = ByteBuffer.wrap(bytes);
        RlpItem transaction = readItem(input);
        if (input.hasRemaining()) {
            throw new SigningError("Unsigned transaction has trailing bytes");
        }
        return transaction.entries(fieldCount);
    }

    byte[] bytes() {
        if (isList) {
            throw new SigningError("Expected an RLP byte string");
        }
        byte[] bytes = new byte[payload.remaining()];
        payload.slice().get(bytes);
        return bytes;
    }

    BigInteger integer() {
        byte[] bytes = bytes();
        if (bytes.length == 0) {
            return BigInteger.ZERO;
        }
        if (bytes.length > 32 || bytes[0] == 0) {
            throw new SigningError("Invalid unsigned integer in transaction");
        }
        return new BigInteger(1, bytes);
    }

    List<RlpItem> entries(int count) {
        ByteBuffer input = listPayload();
        List<RlpItem> items = new ArrayList<>(count);
        while (input.hasRemaining() && items.size() < count) {
            items.add(readItem(input));
        }
        if (items.size() != count || input.hasRemaining()) {
            throw new SigningError("Expected exactly " + count + " RLP entries");
        }
        return items;
    }

    void forEachEntry(Consumer<RlpItem> visit) {
        ByteBuffer input = listPayload();
        while (input.hasRemaining()) {
            visit.accept(readItem(input));
        }
    }

    private ByteBuffer listPayload() {
        if (!isList) {
            throw new SigningError("Expected an RLP list");
        }
        return payload.slice();
    }

    private static RlpItem readItem(ByteBuffer input) {
        if (!input.hasRemaining()) {
            throw new SigningError("Unsigned transaction ends unexpectedly");
        }
        int prefix = Byte.toUnsignedInt(input.get());
        if (prefix < 0x80) {
            return new RlpItem(false, input.slice(input.position() - 1, 1));
        }
        boolean isList = prefix >= 0xc0;
        int length = prefix - 0x80;
        if (isList) {
            length = prefix - 0xc0;
        }
        if (length > 55) {
            length = readLongLength(input, length - 55);
        }
        if (length > input.remaining()) {
            throw new SigningError("Unsigned transaction has a truncated RLP item");
        }
        ByteBuffer payload = input.slice(input.position(), length);
        input.position(input.position() + length);
        if (!isList && length == 1 && Byte.toUnsignedInt(payload.get(0)) < 0x80) {
            throw new SigningError("Non-canonical RLP byte string");
        }
        return new RlpItem(isList, payload);
    }

    private static int readLongLength(ByteBuffer input, int size) {
        if (size > Integer.BYTES || size > input.remaining() || input.get(input.position()) == 0) {
            throw new SigningError("Invalid RLP length");
        }
        long length = 0;
        for (int i = 0; i < size; i++) {
            length = (length << 8) | Byte.toUnsignedInt(input.get());
        }
        if (length < 56 || length > input.remaining()) {
            throw new SigningError("Invalid RLP payload size");
        }
        return (int) length;
    }
}
