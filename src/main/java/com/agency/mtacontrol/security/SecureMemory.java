package com.agency.mtacontrol.security;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Secure memory handling for sensitive data.
 * Uses Direct ByteBuffers to minimize GC exposure.
 * Implements proper memory wiping per specification.
 */
public final class SecureMemory implements AutoCloseable {

    private ByteBuffer buffer;
    private boolean wiped = false;

    /**
     * Creates secure memory from a char array (typically passwords).
     * The input array is wiped after copying.
     */
    public static SecureMemory fromChars(char[] chars) {
        SecureMemory mem = new SecureMemory();
        ByteBuffer encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars));
        mem.buffer = ByteBuffer.allocateDirect(encoded.remaining());
        mem.buffer.put(encoded);
        mem.buffer.flip();

        // Wipe the temporary encoded buffer
        encoded.clear();
        while (encoded.hasRemaining()) {
            encoded.put((byte) 0);
        }

        // Wipe input
        Arrays.fill(chars, '\0');

        return mem;
    }

    /**
     * Creates secure memory from a byte array.
     * The input array is wiped after copying.
     */
    public static SecureMemory fromBytes(byte[] bytes) {
        SecureMemory mem = new SecureMemory();
        mem.buffer = ByteBuffer.allocateDirect(bytes.length);
        mem.buffer.put(bytes);
        mem.buffer.flip();

        // Wipe input
        Arrays.fill(bytes, (byte) 0);

        return mem;
    }

    private SecureMemory() {
    }

    /**
     * Gets the data as a byte array.
     * WARNING: The returned array should be wiped after use.
     */
    public byte[] toBytes() {
        ensureNotWiped();
        buffer.rewind();
        byte[] result = new byte[buffer.remaining()];
        buffer.get(result);
        buffer.rewind();
        return result;
    }

    /**
     * Gets the data as a char array.
     * WARNING: The returned array should be wiped after use.
     */
    public char[] toChars() {
        ensureNotWiped();
        buffer.rewind();
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        buffer.rewind();

        CharBuffer charBuffer = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(bytes));
        char[] result = new char[charBuffer.remaining()];
        charBuffer.get(result);

        // Wipe temporary byte array
        Arrays.fill(bytes, (byte) 0);

        return result;
    }

    /**
     * Returns the size of the stored data.
     */
    public int size() {
        ensureNotWiped();
        return buffer.remaining();
    }

    /**
     * Wipes the memory and marks as closed.
     */
    public void wipe() {
        if (buffer != null && !wiped) {
            buffer.clear();
            while (buffer.hasRemaining()) {
                buffer.put((byte) 0);
            }
            wiped = true;
        }
    }

    @Override
    public void close() {
        wipe();
    }

    private void ensureNotWiped() {
        if (wiped) {
            throw new IllegalStateException("SecureMemory has been wiped");
        }
    }

    /**
     * Utility method to wipe a char array.
     */
    public static void wipe(char[] array) {
        if (array != null) {
            Arrays.fill(array, '\0');
        }
    }

    /**
     * Utility method to wipe a byte array.
     */
    public static void wipe(byte[] array) {
        if (array != null) {
            Arrays.fill(array, (byte) 0);
        }
    }
}
